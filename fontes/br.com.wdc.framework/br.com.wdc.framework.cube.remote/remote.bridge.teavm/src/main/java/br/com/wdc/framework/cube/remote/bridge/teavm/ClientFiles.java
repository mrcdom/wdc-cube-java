package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The files the user chose, kept by id until the host reads them, and the answers to the host's requests
 * ({@code "fileRequests"}): the bytes it asks for, in pieces of {@link #PIECE} bytes, each in a binary frame — four
 * bytes (big-endian) with the length of a JSON header ({@code {"request", "last"}}, or {@code {"request", "failed"}}),
 * the header, then the bytes —, one file after the other.
 */
public final class ClientFiles {

    /** The size of the pieces a file goes in. */
    public static final int PIECE = 32 * 1024;

    /** How far a file being sent has gone. */
    public record Progress(String id, String name, double sent, double total, boolean done) {
    }

    private final Map<String, ClientFile> files = new HashMap<>();
    private final List<Consumer<Progress>> listeners = new ArrayList<>();
    private final List<Runnable> queue = new ArrayList<>();
    private boolean sending;
    private int ids;

    /** Keeps the files the user chose and tells what an event sends of each: its id, name, size and type. */
    public List<Map<String, Object>> choose(List<? extends ClientFile> chosen) {
        var out = new ArrayList<Map<String, Object>>();
        for (var file : chosen) {
            var id = "c" + ++ids;
            files.put(id, file);
            var told = new LinkedHashMap<String, Object>();
            told.put("id", id);
            told.put("name", file.name());
            told.put("size", (long) file.size());
            told.put("type", file.type() != null ? file.type() : "");
            out.add(told);
        }
        return out;
    }

    /** Tells {@code listener} how each file goes. */
    public void onProgress(Consumer<Progress> listener) {
        listeners.add(listener);
    }

    /** Forgets every file the user chose. */
    public void clear() {
        files.clear();
    }

    /**
     * Forgets the files the form fields of {@code formMap} name (an event's files, a list of them): their event never
     * went.
     */
    public void forgetIn(Map<String, Object> formMap) {
        for (var form : formMap.values()) {
            if (form instanceof Map<?, ?> fields) {
                for (var value : fields.values()) {
                    forget(value);
                }
            }
        }
    }

    private void forget(Object value) {
        if (value instanceof List<?> list) {
            list.forEach(this::forget);
        } else if (value instanceof Map<?, ?> told && told.get("id") instanceof String id
                && told.get("size") instanceof Number) {
            files.remove(id);
        }
    }

    /**
     * Answers the host's requests, after the ones already going out. {@code send} puts a frame on the connection the
     * requests came on and says false once it is gone: the rest is not sent (the host fails those reads).
     */
    public void answer(List<?> requests, Predicate<byte[]> send) {
        for (var request : requests) {
            if (request instanceof Map<?, ?> asked) {
                queue.add(() -> answerOne(asked, send));
            }
        }
        next();
    }

    private void next() {
        if (sending || queue.isEmpty()) {
            return;
        }
        sending = true;
        queue.remove(0)
                .run();
    }

    private void done(boolean connected) {
        sending = false;
        if (!connected) {
            queue.clear();
        }
        next();
    }

    private void answerOne(Map<?, ?> asked, Predicate<byte[]> send) {
        if (!(asked.get("request") instanceof Number number) || !(asked.get("id") instanceof String id)
                || !(asked.get("limit") instanceof Number limit)) {
            done(true);
            return;
        }
        long request = number.longValue();
        boolean head = Boolean.TRUE.equals(asked.get("head"));
        var file = files.get(id);
        if (file == null) {
            done(send.test(frame(header(request, "failed", "gone"), new byte[0])));
            return;
        }
        if (!head && file.size() > limit.doubleValue()) {
            done(send.test(frame(header(request, "failed", "tooLarge"), new byte[0])));
            return;
        }
        double total = head ? Math.min(file.size(), limit.doubleValue()) : file.size();
        piece(request, id, file, 0, total, head, send);
    }

    private void piece(long request, String id, ClientFile file, double from, double total, boolean head,
            Predicate<byte[]> send) {
        double end = Math.min(from + PIECE, total);
        file.read(from, end, bytes -> {
            boolean last = end >= total;
            if (!send.test(frame(header(request, "last", last), bytes))) {
                done(false);
                return;
            }
            for (var listener : listeners) {
                listener.accept(new Progress(id, file.name(), end, total, last));
            }
            if (!last) {
                piece(request, id, file, end, total, head, send);
                return;
            }
            if (!head) {
                files.remove(id); // read whole: the host has it
            }
            done(true);
        }, () -> done(send.test(frame(header(request, "failed", "unreadable"), new byte[0]))));
    }

    private static Map<String, Object> header(long request, String name, Object value) {
        var header = new LinkedHashMap<String, Object>();
        header.put("request", request);
        header.put(name, value);
        return header;
    }

    static byte[] frame(Map<String, Object> header, byte[] bytes) {
        var head = JsonParser.stringify(header)
                .getBytes(StandardCharsets.UTF_8);
        var frame = new byte[4 + head.length + bytes.length];
        frame[0] = (byte) (head.length >>> 24);
        frame[1] = (byte) (head.length >>> 16);
        frame[2] = (byte) (head.length >>> 8);
        frame[3] = (byte) head.length;
        System.arraycopy(head, 0, frame, 4, head.length);
        System.arraycopy(bytes, 0, frame, 4 + head.length, bytes.length);
        return frame;
    }
}
