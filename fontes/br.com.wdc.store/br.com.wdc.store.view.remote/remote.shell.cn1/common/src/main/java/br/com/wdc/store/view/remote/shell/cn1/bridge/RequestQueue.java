package br.com.wdc.store.view.remote.shell.cn1.bridge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * The page's requests waiting for the host (remote protocol 2, {@code conformance/README.md} of the remote
 * framework): numbered from {@code 0} with each page, each kept until the host says it ran it, the ones not sent yet
 * merged into one message. The handshake says the last request the page saw answered and whether the page is new; its
 * answer says the last one the host ran, and the ones after it go again.
 * <p>
 * Not thread-safe: the session uses it on the EDT.
 */
final class RequestQueue {

    /** The requests the host has not said it ran, by id: each {@code {"event": [...], <vsid>: {form}}}. */
    private final TreeMap<Long, Map<String, Object>> requests = new TreeMap<Long, Map<String, Object>>();
    private long requestCount;
    private long lastSentRequestId = -1;
    private long lastProcessedId = -1;
    /** Whether the host answered a handshake of this page, on any of its sockets. */
    private boolean pageAnswered;

    /** Queues the event {@code <vsid>:<code>} with its form (none when empty); returns the request's id. */
    long add(String vsid, int code, Map<String, Object> form) {
        return add(vsid, code, form, null);
    }

    /**
     * Queues the event {@code <vsid>:<code>} with its form and the form data the views kept for it ({@code kept}, by
     * view; the event's own form wins a name both have); returns the request's id.
     */
    long add(String vsid, int code, Map<String, Object> form, Map<String, Map<String, Object>> kept) {
        Map<String, Object> request = new HashMap<String, Object>();
        if (kept != null) {
            for (Map.Entry<String, Map<String, Object>> view : kept.entrySet()) {
                if (!view.getValue().isEmpty()) {
                    request.put(view.getKey(), new HashMap<String, Object>(view.getValue()));
                }
            }
        }
        if (form != null && !form.isEmpty()) {
            @SuppressWarnings("unchecked")
            Map<String, Object> mine = (Map<String, Object>) request.get(vsid);
            if (mine == null) {
                mine = new HashMap<String, Object>();
                request.put(vsid, mine);
            }
            mine.putAll(form);
        }
        List<String> events = new ArrayList<String>();
        events.add(vsid + ":" + code);
        request.put("event", events);
        long requestId = requestCount++;
        requests.put(Long.valueOf(requestId), request);
        return requestId;
    }

    /**
     * The handshake of a socket: the last request seen answered, whether the page is new, its address and key, and the
     * session id that proves its session.
     */
    Map<String, Object> hello(String sessionId, String path, String clientKey, int protocol) {
        Map<String, Object> hello = new HashMap<String, Object>();
        hello.put("requestId", Long.valueOf(lastProcessedId));
        hello.put("newPage", Boolean.valueOf(!pageAnswered));
        hello.put("path", path);
        hello.put("clientKey", clientKey);
        hello.put("appId", sessionId);
        hello.put("protocol", Integer.valueOf(protocol));
        return hello;
    }

    /**
     * The host answered the handshake, having run up to {@code requestId}: the requests after it go again, and one
     * above every request this page made (another page's, under the same session id) numbers the next one after it.
     */
    void handshakeAnswered(long requestId) {
        pageAnswered = true;
        lastSentRequestId = requestId;
        if (requestId >= requestCount) {
            requestCount = requestId + 1;
        }
        answered(requestId);
    }

    /** The host ran up to {@code requestId}: those requests are done. */
    void answered(long requestId) {
        if (requestId > lastProcessedId) {
            requests.headMap(Long.valueOf(requestId + 1))
                    .clear();
            lastProcessedId = requestId;
        }
    }

    /** Whether a request waits to go out. */
    boolean hasUnsent() {
        return lastSentRequestId + 1 < requestCount;
    }

    /**
     * The requests not sent yet, as one message ({@code requestId} the last of them, the events in order, the forms
     * merged by view), now taken as sent; {@code null} when none waits.
     */
    @SuppressWarnings("unchecked")
    Map<String, Object> next() {
        SortedMap<Long, Map<String, Object>> unsent = requests.tailMap(Long.valueOf(lastSentRequestId + 1));
        if (unsent.isEmpty()) {
            return null;
        }
        Map<String, Object> message = new HashMap<String, Object>();
        List<String> events = new ArrayList<String>();
        message.put("event", events);
        for (Map.Entry<Long, Map<String, Object>> entry : unsent.entrySet()) {
            for (Map.Entry<String, Object> field : entry.getValue()
                    .entrySet()) {
                if ("event".equals(field.getKey())) {
                    events.addAll((List<String>) field.getValue());
                } else {
                    Map<String, Object> form = (Map<String, Object>) message.get(field.getKey());
                    if (form == null) {
                        form = new HashMap<String, Object>();
                        message.put(field.getKey(), form);
                    }
                    form.putAll((Map<String, Object>) field.getValue());
                }
            }
            message.put("requestId", entry.getKey());
            lastSentRequestId = entry.getKey()
                    .longValue();
        }
        return message;
    }

    /** A new page: the count starts again, and nothing waits. */
    void reset() {
        requests.clear();
        requestCount = 0;
        lastSentRequestId = -1;
        lastProcessedId = -1;
        pageAnswered = false;
    }
}
