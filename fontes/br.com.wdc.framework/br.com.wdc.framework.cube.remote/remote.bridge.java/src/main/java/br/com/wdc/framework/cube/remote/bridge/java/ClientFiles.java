package br.com.wdc.framework.cube.remote.bridge.java;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;

/**
 * The files the user chose, kept by id until the host reads them, and the answers to the host's requests
 * ({@code "fileRequests"}): the bytes it asks for, in pieces of {@link #PIECE} bytes, each in a binary frame — four
 * bytes (big-endian) with the length of a JSON header ({@code {"request", "last"}}, or {@code {"request", "failed"}}),
 * the header, then the bytes —, one file after the other, off the session's lock.
 */
final class ClientFiles {

    private static final Logger LOG = LoggerFactory.getLogger(ClientFiles.class);
    private static final Gson GSON = new Gson();

    /** The size of the pieces a file goes in. */
    static final int PIECE = 32 * 1024;

    /** What reads a kept file's bytes, each time the host asks for them. */
    @FunctionalInterface
    interface Source {

        InputStream open() throws IOException;
    }

    /** A file the user chose: its name, type and size, and what reads it. */
    record Kept(String name, String type, long size, Source source) {

        InputStream open() throws IOException {
            return source.open();
        }
    }

    /** A file given as its bytes, with the name it goes by. */
    record Bytes(String name, String type, byte[] content) {
    }

    private final Map<String, Kept> files = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();
    private final ExecutorService sending = Executors.newSingleThreadExecutor(r -> {
        var thread = new Thread(r, "host-client-files");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * Keeps the files the user chose — each a {@link Path}, a {@link java.io.File} or {@link Bytes}; inside this
     * package also a {@link Kept}, with a source of its own — and tells what an event sends of each: its id, name, size
     * and type.
     */
    List<Map<String, Object>> choose(List<?> chosen) {
        var out = new ArrayList<Map<String, Object>>();
        for (var file : chosen) {
            var kept = keep(file);
            var id = "c" + ids.incrementAndGet();
            files.put(id, kept);
            var told = new LinkedHashMap<String, Object>();
            told.put("id", id);
            told.put("name", kept.name());
            told.put("size", kept.size());
            told.put("type", kept.type());
            out.add(told);
        }
        return out;
    }

    private static Kept keep(Object file) {
        try {
            if (file instanceof Kept kept) {
                return kept;
            }
            if (file instanceof Bytes given) {
                var content = given.content().clone();
                return new Kept(given.name(), given.type() != null ? given.type() : "", content.length,
                        () -> new java.io.ByteArrayInputStream(content));
            }
            var path = file instanceof java.io.File f ? f.toPath() : (Path) file;
            var type = Files.probeContentType(path);
            return new Kept(path.getFileName().toString(), type != null ? type : "", Files.size(path),
                    () -> Files.newInputStream(path));
        } catch (ClassCastException e) {
            throw new IllegalArgumentException("a chosen file is a Path, a File or ClientFiles.Bytes: " + file, e);
        } catch (IOException e) {
            throw new IllegalArgumentException("a chosen file cannot be read: " + file, e);
        }
    }

    /**
     * Answers the host's requests, after the ones already going out. {@code send} puts a frame on the connection the
     * requests came on and says false once it is gone: the rest is not sent (the host fails those reads).
     */
    void answer(List<?> requests, Predicate<ByteBuffer> send) {
        sending.execute(() -> {
            for (var request : requests) {
                if (request instanceof Map<?, ?> asked && !answerOne(asked, send)) {
                    return;
                }
            }
        });
    }

    void close() {
        sending.shutdownNow();
        files.clear();
    }

    /**
     * Forgets the files the form fields of {@code formMap} name (an event's files, a list of them): their event never
     * went.
     */
    void forgetIn(Map<String, ? extends Map<String, Object>> formMap) {
        for (var form : formMap.values()) {
            form.values()
                    .forEach(this::forget);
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

    private boolean answerOne(Map<?, ?> asked, Predicate<ByteBuffer> send) {
        if (!(asked.get("request") instanceof Number number) || !(asked.get("id") instanceof String id)
                || !(asked.get("limit") instanceof Number limit)) {
            LOG.warn("A file request that is not one: {}", asked);
            return true;
        }
        long request = number.longValue();
        boolean head = Boolean.TRUE.equals(asked.get("head"));
        var file = files.get(id);
        if (file == null) {
            return send.test(frame(header(request, "failed", "gone"), new byte[0], 0));
        }
        if (!head && file.size() > limit.longValue()) {
            return send.test(frame(header(request, "failed", "tooLarge"), new byte[0], 0));
        }
        long total = head ? Math.min(file.size(), limit.longValue()) : file.size();
        try (var in = file.open()) {
            var buffer = new byte[PIECE];
            long sent = 0;
            do {
                int want = (int) Math.min(PIECE, total - sent);
                int got = in.readNBytes(buffer, 0, want);
                if (got < want) {
                    return send.test(frame(header(request, "failed", "unreadable"), new byte[0], 0));
                }
                sent += got;
                if (!send.test(frame(header(request, "last", sent >= total), buffer, got))) {
                    return false;
                }
            } while (sent < total);
        } catch (IOException e) {
            return send.test(frame(header(request, "failed", "unreadable"), new byte[0], 0));
        }
        if (!head) {
            files.remove(id); // read whole: the host has it
        }
        return true;
    }

    private static Map<String, Object> header(long request, String name, Object value) {
        var header = new LinkedHashMap<String, Object>();
        header.put("request", request);
        header.put(name, value);
        return header;
    }

    static ByteBuffer frame(Map<String, Object> header, byte[] bytes, int length) {
        var head = GSON.toJson(header)
                .getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(4 + head.length + length)
                .putInt(head.length)
                .put(head)
                .put(bytes, 0, length)
                .flip();
    }
}
