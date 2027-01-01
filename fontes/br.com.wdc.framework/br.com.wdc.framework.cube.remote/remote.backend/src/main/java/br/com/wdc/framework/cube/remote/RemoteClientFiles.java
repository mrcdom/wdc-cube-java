package br.com.wdc.framework.cube.remote;

import java.io.ByteArrayOutputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import br.com.wdc.framework.commons.function.ThrowingSupplier;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import br.com.wdc.framework.cube.ChosenFile;
import br.com.wdc.framework.cube.ClientFileException;
import br.com.wdc.framework.cube.ClientFileException.Reason;

/**
 * The files a session reads from its client ({@link br.com.wdc.framework.cube.CubeApplication#clientFile}): each
 * read goes in the next message as a request ({@code "fileRequests"}), and the client answers on the same connection,
 * in binary frames of pieces of the file. The connection is the authority: only the client of this session's socket
 * can answer, and only what was asked.
 *
 * <p>
 * A frame is four bytes (big-endian) with the length of its header, the header in JSON — {@code {"request": n}}, with
 * {@code "last": true} on the last piece, or {@code {"request": n, "failed": "tooLarge" | "unreadable" | "gone"}} — and
 * the piece. A frame whose {@code "last"} is there and is no JSON boolean is dropped. A read waits
 * {@link #IDLE_MILLIS} at most without a piece of any file of the session — the client sends them one after another,
 * so a piece of one keeps alive the reads waiting behind it —; a connection that ends fails the reads it carried.
 * </p>
 */
final class RemoteClientFiles {

    /** The longest a read waits for the next piece of its file. */
    static final long IDLE_MILLIS = 30_000;

    /** The longest header a frame may carry. */
    private static final int MAX_HEADER = 1024;

    private static final Log LOG = Log.getLogger(RemoteClientFiles.class);

    private final class Read {
        final long request;
        final ChosenFile file;
        final long limit;
        final boolean head;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final CompletableFuture<byte[]> done = new CompletableFuture<>();
        volatile long lastHeard = System.currentTimeMillis();

        Read(long request, ChosenFile file, long limit, boolean head) {
            this.request = request;
            this.file = file;
            this.limit = limit;
            this.head = head;
        }

        void fail(Reason reason, String why) {
            reads.remove(this.request);
            this.done.completeExceptionally(new ClientFileException(reason, this.file.name() + ": " + why));
        }
    }

    private final AtomicLong requests = new AtomicLong();
    private final Map<Long, Read> reads = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Read> due = new ConcurrentLinkedQueue<>();
    private final Runnable flush;
    private final long idleMillis;

    /** @param flush asks for a message, which carries the requests due */
    RemoteClientFiles(Runnable flush) {
        this(flush, IDLE_MILLIS);
    }

    /** With another wait than {@link #IDLE_MILLIS}, for a test. */
    RemoteClientFiles(Runnable flush, long idleMillis) {
        this.flush = flush;
        this.idleMillis = idleMillis;
    }

    /**
     * Asks the client for the file, in the next message, and answers the call that waits for it, off the turn of the
     * actions.
     */
    ThrowingSupplier<byte[]> request(ChosenFile file, long limit, boolean head) {
        var read = new Read(this.requests.incrementAndGet(), file, limit, head);
        this.reads.put(read.request, read);
        this.due.add(read);
        this.flush.run();
        return () -> this.await(read);
    }

    private byte[] await(Read read) throws ClientFileException {
        try {
            while (true) {
                try {
                    return read.done.get(this.idleMillis, TimeUnit.MILLISECONDS);
                } catch (TimeoutException e) {
                    if (System.currentTimeMillis() - read.lastHeard >= this.idleMillis) {
                        read.fail(Reason.GONE, "the client sent nothing for " + this.idleMillis + " ms");
                    }
                }
            }
        } catch (ExecutionException e) {
            if (e.getCause() instanceof ClientFileException failure) {
                throw failure;
            }
            throw new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            read.fail(Reason.GONE, "interrupted");
            throw new ClientFileException(Reason.GONE, read.file.name() + ": interrupted");
        } finally {
            this.reads.remove(read.request);
            this.due.remove(read);
        }
    }

    /** Whether a message is due to carry requests. */
    boolean hasRequestsDue() {
        return !this.due.isEmpty();
    }

    /** The requests a message is to carry, taken off the queue: each one is asked once, unless it goes back. */
    Requests takeRequests() {
        var taken = new ArrayList<Read>();
        Read read;
        while ((read = this.due.poll()) != null) {
            taken.add(read);
        }
        return new Requests(taken);
    }

    /** Requests taken for a message ({@link #takeRequests}). */
    final class Requests {

        private final List<Read> taken;

        private Requests(List<Read> taken) {
            this.taken = taken;
        }

        /**
         * Puts the requests back on the queue: the message that carried them did not go. A read that ended meanwhile
         * stays out.
         */
        void putBack() {
            for (var read : this.taken) {
                if (RemoteClientFiles.this.reads.get(read.request) == read) {
                    RemoteClientFiles.this.due.add(read);
                }
            }
        }
    }

    /** Writes the requests taken, {@code "fileRequests": [{"request", "id", "limit", "head"}]}. */
    void writeRequests(ExtensibleObjectOutput json, Requests requests) {
        if (requests.taken.isEmpty()) {
            return;
        }
        json.name("fileRequests");
        json.beginArray();
        for (var read : requests.taken) {
            json.beginObject();
            json.name("request").value(read.request);
            json.name("id").value(read.file.id());
            json.name("limit").value(read.limit);
            if (read.head) {
                json.name("head").value(true);
            }
            json.endObject();
        }
        json.endArray();
    }

    /** A frame the client sent: a piece of a file asked for, or why it cannot send it. */
    void receive(ByteBuffer frame) {
        if (!frame.hasArray()) {
            var copy = ByteBuffer.allocate(frame.remaining());
            copy.put(frame).flip();
            frame = copy;
        }
        JsonObject header;
        try {
            var length = frame.getInt();
            if (length <= 0 || length > MAX_HEADER || length > frame.remaining()) {
                LOG.warn("A file frame with a header of {} bytes", length);
                return;
            }
            var text = new byte[length];
            frame.get(text);
            header = JsonParser.parseString(new String(text, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (BufferUnderflowException | IllegalStateException | JsonParseException e) {
            LOG.warn("A file frame that does not parse: {}", e.getMessage());
            return;
        }
        Read read;
        try {
            read = this.reads.get(header.get("request").getAsLong());
        } catch (RuntimeException e) {
            LOG.warn("A file frame with no request: {}", header);
            return;
        }
        if (read == null) {
            // a read that failed already, or a request never made: what the client still sends of it is dropped
            return;
        }
        var lastValue = header.get("last");
        if (lastValue != null && !(lastValue.isJsonPrimitive() && lastValue.getAsJsonPrimitive().isBoolean())) {
            LOG.warn("A file frame whose last is no boolean: {}", header);
            return;
        }
        // the client sends the files one after another: a piece of one keeps alive the reads waiting behind it
        var now = System.currentTimeMillis();
        for (var waiting : this.reads.values()) {
            waiting.lastHeard = now;
        }
        if (header.has("failed")) {
            var failed = header.get("failed").isJsonPrimitive() ? header.get("failed").getAsString() : "";
            read.fail(switch (failed) {
                case "tooLarge" -> Reason.TOO_LARGE;
                case "unreadable" -> Reason.UNREADABLE;
                default -> Reason.GONE;
            }, "the client says " + failed);
            return;
        }
        var piece = frame.remaining();
        synchronized (read) {
            if (read.bytes.size() + (long) piece > read.limit) {
                if (!read.head) {
                    read.fail(Reason.TOO_LARGE, "more than " + read.limit + " bytes");
                    return;
                }
                piece = (int) (read.limit - read.bytes.size());
            }
            read.bytes.write(frame.array(), frame.arrayOffset() + frame.position(), piece);
            var last = lastValue != null && lastValue.getAsBoolean();
            if (last || read.head && read.bytes.size() >= read.limit) {
                this.reads.remove(read.request);
                read.done.complete(read.bytes.toByteArray());
            }
        }
    }

    /** The connection that carried the reads ended: each fails, and the client is asked again for none. */
    void failAll(String why) {
        this.due.clear();
        for (var read : List.copyOf(this.reads.values())) {
            read.fail(Reason.GONE, why);
        }
    }
}
