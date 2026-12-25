package br.com.wdc.store.view.remote.shell.cn1.bridge;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.JSONParser;
import com.codename1.io.Util;

/**
 * The files the user chose, kept by id until the host reads them, and the answers to the host's requests
 * ({@code "fileRequests"}): the bytes it asks for, in pieces of {@link #PIECE} bytes, each in a binary frame — four
 * bytes (big-endian) with the length of a JSON header ({@code {"request", "last"}}, or {@code {"request", "failed"}}),
 * the header, then the bytes —, one file after the other, on a thread of its own.
 */
public final class Cn1ClientFiles {

    /** The size of the pieces a file goes in. */
    static final int PIECE = 32 * 1024;

    /** A file the user chose: a path of the {@link FileSystemStorage}, or bytes, with the name it goes by. */
    public static final class Chosen {
        final String name;
        final String type;
        final String path;
        final byte[] bytes;

        private Chosen(String name, String type, String path, byte[] bytes) {
            this.name = name;
            this.type = type != null ? type : "";
            this.path = path;
            this.bytes = bytes;
        }

        /** A file of the device's storage, as the gallery or a file picker gives it. */
        public static Chosen ofPath(String path, String type) {
            int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
            return new Chosen(path.substring(slash + 1), type, path, null);
        }

        /** A file given as its bytes. */
        public static Chosen ofBytes(String name, String type, byte[] bytes) {
            return new Chosen(name, type, null, bytes.clone());
        }

        long size() {
            return bytes != null ? bytes.length : FileSystemStorage.getInstance().getLength(path);
        }

        InputStream open() throws IOException {
            return bytes != null ? new ByteArrayInputStream(bytes)
                    : FileSystemStorage.getInstance().openInputStream(path);
        }
    }

    /** Puts a frame on the connection the requests came on; {@code false} once it is gone. */
    public interface FrameSink {
        boolean send(byte[] frame);
    }

    private final Map<String, Chosen> files = new HashMap<String, Chosen>();
    private final LinkedList<Runnable> work = new LinkedList<Runnable>();
    private long ids;
    private boolean working;

    /** Keeps the files the user chose, and tells what an event sends of each: its id, name, size and type. */
    public synchronized List<Map<String, Object>> choose(List<?> chosen) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Object item : chosen) {
            if (!(item instanceof Chosen)) {
                throw new IllegalArgumentException("a chosen file is a Cn1ClientFiles.Chosen: " + item);
            }
            Chosen file = (Chosen) item;
            String id = "c" + (++ids);
            files.put(id, file);
            Map<String, Object> told = new LinkedHashMap<String, Object>();
            told.put("id", id);
            told.put("name", file.name);
            told.put("size", Long.valueOf(file.size()));
            told.put("type", file.type);
            out.add(told);
        }
        return out;
    }

    /**
     * Answers the host's requests, after the ones already going out; once {@code sink} says the connection is gone,
     * the rest is not sent (the host fails those reads).
     */
    public void answer(final List<?> requests, final FrameSink sink) {
        enqueue(new Runnable() {
            public void run() {
                for (Object request : requests) {
                    if (request instanceof Map && !answerOne((Map<?, ?>) request, sink)) {
                        return;
                    }
                }
            }
        });
    }

    public synchronized void clear() {
        files.clear();
        work.clear();
    }

    private synchronized Chosen kept(String id) {
        return files.get(id);
    }

    private synchronized void forget(String id) {
        files.remove(id);
    }

    private void enqueue(Runnable task) {
        synchronized (this) {
            work.add(task);
            if (working) {
                return;
            }
            working = true;
        }
        Thread thread = new Thread(new Runnable() {
            public void run() {
                while (true) {
                    Runnable next;
                    synchronized (Cn1ClientFiles.this) {
                        if (work.isEmpty()) {
                            working = false;
                            return;
                        }
                        next = work.removeFirst();
                    }
                    next.run();
                }
            }
        }, "client-files");
        thread.start();
    }

    private boolean answerOne(Map<?, ?> asked, FrameSink sink) {
        Object number = asked.get("request");
        Object id = asked.get("id");
        Object limitValue = asked.get("limit");
        if (!(number instanceof Number) || !(id instanceof String) || !(limitValue instanceof Number)) {
            return true;
        }
        long request = ((Number) number).longValue();
        long limit = ((Number) limitValue).longValue();
        boolean head = Boolean.TRUE.equals(asked.get("head")) || "true".equals(String.valueOf(asked.get("head")));
        Chosen file = kept((String) id);
        if (file == null) {
            return sink.send(frame(header(request, "failed", "gone"), new byte[0], 0));
        }
        long size = file.size();
        if (!head && size > limit) {
            return sink.send(frame(header(request, "failed", "tooLarge"), new byte[0], 0));
        }
        long total = head ? Math.min(size, limit) : size;
        InputStream in = null;
        try {
            in = file.open();
            byte[] buffer = new byte[PIECE];
            long sent = 0;
            do {
                int want = (int) Math.min(PIECE, total - sent);
                int got = readFully(in, buffer, want);
                if (got < want) {
                    return sink.send(frame(header(request, "failed", "unreadable"), new byte[0], 0));
                }
                sent += got;
                if (!sink.send(frame(header(request, "last", Boolean.valueOf(sent >= total)), buffer, got))) {
                    return false;
                }
            } while (sent < total);
        } catch (IOException e) {
            return sink.send(frame(header(request, "failed", "unreadable"), new byte[0], 0));
        } finally {
            Util.cleanup(in);
        }
        if (!head) {
            forget((String) id); // read whole: the host has it
        }
        return true;
    }

    private static int readFully(InputStream in, byte[] buffer, int want) throws IOException {
        int got = 0;
        while (got < want) {
            int n = in.read(buffer, got, want - got);
            if (n < 0) {
                break;
            }
            got += n;
        }
        return got;
    }

    private static Map<String, Object> header(long request, String name, Object value) {
        Map<String, Object> header = new LinkedHashMap<String, Object>();
        header.put("request", Long.valueOf(request));
        header.put(name, value);
        return header;
    }

    static byte[] frame(Map<String, Object> header, byte[] bytes, int length) {
        byte[] head;
        try {
            head = JSONParser.mapToJson(header).getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
        byte[] frame = new byte[4 + head.length + length];
        frame[0] = (byte) (head.length >>> 24);
        frame[1] = (byte) (head.length >>> 16);
        frame[2] = (byte) (head.length >>> 8);
        frame[3] = (byte) head.length;
        System.arraycopy(head, 0, frame, 4, head.length);
        System.arraycopy(bytes, 0, frame, 4 + head.length, length);
        return frame;
    }
}
