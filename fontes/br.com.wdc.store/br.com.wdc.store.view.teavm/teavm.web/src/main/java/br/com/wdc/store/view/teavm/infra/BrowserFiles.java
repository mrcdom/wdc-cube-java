package br.com.wdc.store.view.teavm.infra;

import java.util.function.Consumer;

import org.teavm.jso.JSBody;
import org.teavm.jso.JSFunctor;
import org.teavm.jso.JSObject;
import org.teavm.jso.typedarrays.Int8Array;

/**
 * The browser's files for a view whose presenters run in the page: a {@code File} the user chose, read whole, and
 * bytes saved as a file through a link to a {@code Blob}.
 */
public final class BrowserFiles {

    private BrowserFiles() {
    }

    @JSFunctor
    private interface BytesCallback extends JSObject {
        void accept(Int8Array bytes);
    }

    @JSBody(params = "file", script = "return String(file.name || '');")
    public static native String name(JSObject file);

    @JSBody(params = "file", script = "return String(file.type || '');")
    public static native String type(JSObject file);

    @JSBody(params = "file", script = "return Number(file.size || 0);")
    public static native double size(JSObject file);

    /** Reads all of {@code file}: {@code onBytes} gets its bytes, or {@code null} when it cannot be read. */
    public static void read(JSObject file, Consumer<byte[]> onBytes) {
        readAll(file, bytes -> onBytes.accept(bytes != null ? bytes.copyToJavaArray() : null));
    }

    @JSBody(params = { "file", "done" }, script = "file.arrayBuffer()"
            + ".then(function (buffer) { done(new Int8Array(buffer)); }, function () { done(null); });")
    private static native void readAll(JSObject file, BytesCallback done);

    /** Saves {@code bytes} under {@code name}, or opens them in a new tab when {@code inline}. */
    public static void save(String name, String type, byte[] bytes, boolean inline) {
        saveBlob(name, type, Int8Array.fromJavaArray(bytes), inline);
    }

    @JSBody(params = { "name", "type", "bytes", "inline" }, script = ""
            + "var url = URL.createObjectURL(new Blob([bytes], { type: type }));"
            + "var link = document.createElement('a');"
            + "link.href = url;"
            + "if (inline) { link.target = '_blank'; link.rel = 'noopener'; } else { link.download = name; }"
            + "link.style.display = 'none';"
            + "document.body.appendChild(link);"
            + "link.click();"
            + "link.remove();"
            + "setTimeout(function () { URL.revokeObjectURL(url); }, 60000);")
    private static native void saveBlob(String name, String type, Int8Array bytes, boolean inline);
}
