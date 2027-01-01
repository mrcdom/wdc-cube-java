package br.com.wdc.framework.cube;

/**
 * A file the view saves at once ({@link Download}): a one-time notice, which empties when the file is fetched — a
 * remote host empties it when the client fetches its address, a local view takes it with {@code setSilently(null)}
 * while drawing. Sent again after a reconnection, a download not fetched yet is saved then; one fetched already is
 * gone, and is not saved twice. Made with {@code downloadProp("receipt")}.
 */
public final class DownloadProp extends Prop<Download> {

    DownloadProp(Scope owner, String name) {
        super(owner, name, null, false);
    }

    @Override
    public void set(Download download) {
        super.set(download);
        if (download != null) {
            download.whenFetched(() -> {
                if (this.get() == download) {
                    super.set(null);
                }
            });
        }
    }
}
