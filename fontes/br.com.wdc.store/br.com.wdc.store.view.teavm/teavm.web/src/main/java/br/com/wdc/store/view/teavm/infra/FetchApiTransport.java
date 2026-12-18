package br.com.wdc.store.view.teavm.infra;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.teavm.interop.Async;
import org.teavm.interop.AsyncCallback;
import org.teavm.jso.JSBody;
import org.teavm.jso.ajax.XMLHttpRequest;
import org.teavm.jso.typedarrays.Int8Array;

import br.com.wdc.framework.api.ApiTransport;

/**
 * The browser's {@link ApiTransport}: an XMLHttpRequest, waited for through a TeaVM coroutine, so the call looks
 * synchronous to the presenters without blocking the page.
 * <p>
 * The answer is read with the {@code x-user-defined} charset, one char per byte ({@link #bytesOf}): read as text, a
 * byte that is not valid UTF-8 would be lost (an image), and the JSON is decoded from the bytes as UTF-8.
 */
public final class FetchApiTransport implements ApiTransport {

    private final String baseUrl;

    /** @param baseUrl the API's base, such as {@code /api} or {@code https://host/api} */
    public FetchApiTransport(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    @Override
    public Response send(String method, String path, Map<String, String> headers, byte[] body) {
        var result = xhr(method, baseUrl + path, headerLines(headers), body);
        if (result.status == 0) {
            throw new UncheckedIOException(new IOException(method + " " + path + " did not reach the server"));
        }
        var answerHeaders = headersOf(result.headers);
        var contentType = answerHeaders.get("content-type");
        if (contentType != null) {
            var semicolon = contentType.indexOf(';');
            contentType = (semicolon < 0 ? contentType : contentType.substring(0, semicolon)).trim();
            if (contentType.isEmpty()) {
                contentType = null;
            }
        }
        return new Response(result.status, contentType, result.body == null ? new byte[0] : bytesOf(result.body),
                answerHeaders);
    }

    @Override
    public String newId() {
        return newUuid();
    }

    // :: Internal

    /** The headers as one array, each name followed by its value. */
    private static String[] headerLines(Map<String, String> headers) {
        var lines = new String[headers.size() * 2];
        var i = 0;
        for (var header : headers.entrySet()) {
            lines[i++] = header.getKey();
            lines[i++] = header.getValue();
        }
        return lines;
    }

    /** The answer's headers from {@code getAllResponseHeaders()}: one {@code name: value} per line. */
    private static Map<String, String> headersOf(String all) {
        var headers = new LinkedHashMap<String, String>();
        if (all == null) {
            return headers;
        }
        for (var line : all.split("\r?\n")) {
            var colon = line.indexOf(':');
            if (colon > 0) {
                var name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                headers.putIfAbsent(name, line.substring(colon + 1).trim());
            }
        }
        return headers;
    }

    @Async
    private static native Result xhr(String method, String url, String[] headers, byte[] body);

    @SuppressWarnings("java:S1144") // called by TeaVM's @Async machinery
    private static void xhr(String method, String url, String[] headers, byte[] body, AsyncCallback<Result> callback) {
        var xhr = new XMLHttpRequest();
        xhr.open(method, url);
        for (var i = 0; i + 1 < headers.length; i += 2) {
            xhr.setRequestHeader(headers[i], headers[i + 1]);
        }
        xhr.overrideMimeType("text/plain; charset=x-user-defined");
        xhr.setOnReadyStateChange(() -> {
            if (xhr.getReadyState() != XMLHttpRequest.DONE) {
                return;
            }
            callback.complete(new Result(xhr.getStatus(), xhr.getAllResponseHeaders(), xhr.getResponseText()));
        });
        if (body != null) {
            xhr.send(Int8Array.copyFromJavaArray(body));
        } else {
            xhr.send();
        }
    }

    /** The bytes of an answer read with {@code x-user-defined}: each char carries one byte in its low 8 bits. */
    private static byte[] bytesOf(String text) {
        var bytes = new byte[text.length()];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) text.charAt(i);
        }
        return bytes;
    }

    /**
     * A random UUID (v4). crypto.getRandomValues works outside a secure context, unlike crypto.randomUUID (plain HTTP
     * away from localhost); Math.random only without crypto at all.
     */
    @JSBody(params = {}, script = ""
            + "var b = new Uint8Array(16);"
            + "if (self.crypto && self.crypto.getRandomValues) { self.crypto.getRandomValues(b); }"
            + "else { for (var i = 0; i < 16; i++) { b[i] = Math.random() * 256 | 0; } }"
            + "b[6] = (b[6] & 0x0f) | 0x40; b[8] = (b[8] & 0x3f) | 0x80;"
            + "var h = []; for (var j = 0; j < 16; j++) { h.push((b[j] + 0x100).toString(16).substring(1)); }"
            + "return h.slice(0, 4).join('') + '-' + h.slice(4, 6).join('') + '-' + h.slice(6, 8).join('') + '-'"
            + "    + h.slice(8, 10).join('') + '-' + h.slice(10, 16).join('');")
    private static native String newUuid();

    private static final class Result {
        final int status;
        final String headers;
        final String body;

        Result(int status, String headers, String body) {
            this.status = status;
            this.headers = headers;
            this.body = body;
        }
    }

}
