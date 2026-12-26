package br.com.wdc.framework.cube;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import br.com.wdc.framework.commons.function.ThrowingSupplier;

/**
 * Content a presenter hands the user — built (a CSV export) or stored (an attachment) — for a view to open or save. A
 * prop holds it: a link the user follows (a {@code Prop<Download>}, or one in a list), or a file to save at once (a
 * {@link DownloadProp}, which empties once the file is fetched). Each technology turns it into what it serves: a remote
 * host into a short-lived signed address of the session's ({@code {"name", "type", "url"}}), Vaadin into a resource,
 * SWT into a file saved where the user says.
 *
 * <p>
 * The content is read when the file is fetched, off the turn of the actions; built content is given as bytes, stored
 * content as a supplier that reads it. Each download is its own: two are equal only when they are the same one.
 * </p>
 */
public final class Download {

    /** Content to save: {@code Content-Disposition: attachment}. */
    public static Download of(String name, String type, byte[] content) {
        Objects.requireNonNull(content, "content");
        var copy = content.clone();
        return new Download(name, type, false, () -> copy);
    }

    /** Content to save, read when the file is fetched. */
    public static Download of(String name, String type, ThrowingSupplier<byte[]> content) {
        return new Download(name, type, false, Objects.requireNonNull(content, "content"));
    }

    private final String name;
    private final String type;
    private final boolean inline;
    private final ThrowingSupplier<byte[]> content;
    private final List<Runnable> fetchedListeners = new ArrayList<>();

    private Download(String name, String type, boolean inline, ThrowingSupplier<byte[]> content) {
        this.name = Objects.requireNonNull(name, "name");
        this.type = Objects.requireNonNull(type, "type");
        this.inline = inline;
        this.content = content;
    }

    /**
     * The same content, to show rather than save ({@code Content-Disposition: inline}: a PDF in a tab of its own). A
     * remote host serves it in a sandbox of its own, so that what it holds cannot act as the page.
     */
    public Download inline() {
        return new Download(this.name, this.type, true, this.content);
    }

    public String name() {
        return this.name;
    }

    public String type() {
        return this.type;
    }

    public boolean isInline() {
        return this.inline;
    }

    /** The content; called by the host when the file is fetched, off the turn of the actions. */
    public byte[] content() throws Exception {
        return this.content.getThrows();
    }

    /** Runs {@code listener}, in a turn of the actions, once the file was fetched. */
    synchronized void whenFetched(Runnable listener) {
        this.fetchedListeners.add(listener);
    }

    /**
     * The file was fetched: what waits for it runs ({@link DownloadProp} empties). Called by a host that serves the file
     * at an address, once its body was written whole, in a turn of the actions of the application whose scope holds
     * it. A local view calls it never: it takes a {@link DownloadProp}'s file while drawing, with
     * {@code setSilently(null)}, like any one-time notice.
     */
    public void fetched() {
        List<Runnable> listeners;
        synchronized (this) {
            listeners = List.copyOf(this.fetchedListeners);
            this.fetchedListeners.clear();
        }
        listeners.forEach(Runnable::run);
    }
}
