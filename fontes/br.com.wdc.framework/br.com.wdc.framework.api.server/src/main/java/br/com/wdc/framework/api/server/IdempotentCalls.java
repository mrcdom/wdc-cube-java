package br.com.wdc.framework.api.server;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;

/**
 * Carries a write out once per call, however many times it arrives.
 * <p>
 * A client sends each write with an id of its own ({@value br.com.wdc.framework.api.Api#REQUEST_ID_HEADER}). An HTTP
 * client may send a call again by itself — a browser does, when the connection it reused drops before the answer —
 * and the server may have carried the first one out: the write would be made twice. Here the answer of a write that
 * succeeded is kept, for its owner (the user and the client, or the client alone of a call without a user), its id and
 * its call (method and address as sent; without a user, the body too), for {@link #RETENTION_MS}: the same call again
 * gets that answer, and is not carried out. One that comes while the first is still running waits for it, for
 * {@link #WAIT_MS} at most; past that it is answered {@link Api.Error#IN_PROGRESS}.
 * <p>
 * A write that failed is not kept: its transaction rolled back, so the same call again is carried out. The same id on
 * another call is another call, and is carried out. The answers live in this instance's memory: a call sent again
 * comes right after the first, on the connection the client already has.
 */
final class IdempotentCalls {

    /** How long an answer is kept: a call sent again comes within seconds. */
    static final long RETENTION_MS = 120_000L;
    /** How many answers at most: past it, the oldest go first. */
    static final int MAX_ANSWERS = 20_000;
    /** How long a repeated call waits for the first one to finish. */
    static final long WAIT_MS = 30_000L;
    /** The longest id accepted (a UUID has 36 characters). */
    static final int MAX_ID_LENGTH = 64;
    /** A call longer than this enters the key by its SHA-256, to keep the keys bounded. */
    static final int MAX_CALL_LENGTH = 256;

    private static final class Entry {
        /** The answer of the write that succeeded; {@code null} when it failed. */
        final CompletableFuture<ApiResponse> answer = new CompletableFuture<>();
        final long at = System.currentTimeMillis();
    }

    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final AtomicLong lastSweep = new AtomicLong();
    private final long waitMs;

    IdempotentCalls() {
        this(WAIT_MS);
    }

    /** @param waitMs how long a repeated call waits for the first one to finish; a test passes a short one */
    IdempotentCalls(long waitMs) {
        this.waitMs = waitMs;
    }

    /**
     * The answer of {@code write} for the call, carried out unless the same call (requester, id and call) already was
     * or is being carried out.
     *
     * @param requester whose the call is ({@code user:<id>}, {@code client:<id>}): the same call of another
     *                  requester is another call
     * @param requestId the id the client gave the call
     * @param call      the method and the address as sent
     */
    ApiResponse run(String requester, String requestId, String call, Supplier<ApiResponse> write) {
        sweep();
        var key = requester + "\n" + requestId.trim() + "\n" + bounded(call);
        while (true) {
            var mine = new Entry();
            var first = entries.putIfAbsent(key, mine);
            if (first == null) {
                return carryOut(key, mine, write);
            }
            var answer = awaitAnswer(first);
            if (answer != null) {
                return answer;
            }
            // the first one failed and left nothing behind: this one is carried out
            entries.remove(key, first);
        }
    }

    private ApiResponse carryOut(String key, Entry mine, Supplier<ApiResponse> write) {
        ApiResponse answer;
        try {
            answer = write.get();
        } catch (RuntimeException | Error failed) {
            entries.remove(key, mine);
            mine.answer.complete(null);
            throw failed;
        }
        if (answer.status() / 100 != 2) {
            entries.remove(key, mine);
            mine.answer.complete(null);
        } else {
            mine.answer.complete(answer);
        }
        return answer;
    }

    /**
     * The answer of the first copy, once it is there; {@code null} when the first failed.
     *
     * @throws ApiException {@link Api.Error#IN_PROGRESS} when the first is still running past the wait: the client
     *                      sends the copy again later
     */
    private ApiResponse awaitAnswer(Entry first) {
        try {
            return first.answer.get(waitMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException stillRunning) {
            throw new ApiException(Api.Error.IN_PROGRESS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(Api.Error.IN_PROGRESS);
        } catch (ExecutionException cannotHappen) {
            return null;
        }
    }

    private static String bounded(String call) {
        if (call.length() <= MAX_CALL_LENGTH) {
            return call;
        }
        return "sha256:" + sha256(call.getBytes(StandardCharsets.UTF_8));
    }

    /** The SHA-256 of {@code bytes}, in hexadecimal. */
    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256")
                            .digest(bytes));
        } catch (NoSuchAlgorithmException cannotHappen) {
            throw new IllegalStateException(cannotHappen);
        }
    }

    /**
     * Lets go of the answers past their retention, and of the oldest when there are too many; at most once a second,
     * unless there are too many.
     */
    private void sweep() {
        var now = System.currentTimeMillis();
        var last = lastSweep.get();
        if (entries.size() < MAX_ANSWERS && (now - last < 1_000L || !lastSweep.compareAndSet(last, now))) {
            return;
        }
        var deadline = now - RETENTION_MS;
        entries.entrySet()
                .removeIf(e -> e.getValue().answer.isDone() && e.getValue().at < deadline);
        if (entries.size() >= MAX_ANSWERS) {
            entries.entrySet()
                    .stream()
                    .filter(e -> e.getValue().answer.isDone())
                    .sorted((a, b) -> Long.compare(a.getValue().at, b.getValue().at))
                    .limit(entries.size() - MAX_ANSWERS / 2L)
                    .toList()
                    .forEach(e -> entries.remove(e.getKey(), e.getValue()));
        }
    }

    /** How many answers are kept (for tests). */
    int size() {
        return entries.size();
    }

}
