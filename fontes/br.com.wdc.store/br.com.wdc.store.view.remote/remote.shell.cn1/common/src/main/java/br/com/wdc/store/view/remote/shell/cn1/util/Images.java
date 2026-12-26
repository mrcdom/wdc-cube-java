package br.com.wdc.store.view.remote.shell.cn1.util;

import com.codename1.io.Storage;
import com.codename1.ui.EncodedImage;
import com.codename1.ui.Image;
import com.codename1.ui.URLImage;

import br.com.wdc.store.view.remote.shell.cn1.theme.Colors;

/**
 * Product images via {@code /image/product/{id}.png} (asynchronous download + Storage cache).
 *
 * <p>
 * The cache lives for one run of the app: {@link #setBaseUrl} (at startup) deletes the entries an earlier run left,
 * so an image changed on the server shows on the next start, and a cache never outlives the backend it came from.
 * </p>
 */
public final class Images {

    /** Prefix of the cache's Storage entries. */
    private static final String ENTRY_PREFIX = "prod_";

    private static String baseUrl = "";

    private Images() {
        // NOOP
    }

    /** Sets the backend the images come from and clears the cache of an earlier run. */
    public static void setBaseUrl(String url) {
        baseUrl = url != null ? url : "";
        clearCache();
    }

    private static void clearCache() {
        try {
            Storage storage = Storage.getInstance();
            String[] entries = storage.listEntries();
            if (entries == null) {
                return;
            }
            for (String entry : entries) {
                if (entry != null && entry.startsWith(ENTRY_PREFIX)) {
                    storage.deleteStorageFile(entry);
                }
            }
        } catch (RuntimeException e) {
            com.codename1.io.Log.e(e); // a cache left behind is only stale images, not a failure
        }
    }

    public static Image product(long id, int size) {
        return product(id, 0, size);
    }

    /**
     * The image as replaced {@code version} times on this screen (the product scope's {@code imageVersion}): its
     * address stays the same, so a version above 0 is another address ({@code ?v=}, which the route ignores) and
     * another entry of the storage, fetched again.
     */
    public static Image product(long id, int version, int size) {
        EncodedImage placeholder = EncodedImage.createFromImage(Image.createImage(size, size, Colors.IMAGE_PLACEHOLDER), false);
        String url = baseUrl + "/image/product/" + id + ".png" + (version > 0 ? "?v=" + version : "");
        String storage = ENTRY_PREFIX + id + "_" + size + (version > 0 ? "_v" + version : "") + ".png";
        return URLImage.createToStorage(placeholder, storage, url, URLImage.RESIZE_SCALE_TO_FILL);
    }
}
