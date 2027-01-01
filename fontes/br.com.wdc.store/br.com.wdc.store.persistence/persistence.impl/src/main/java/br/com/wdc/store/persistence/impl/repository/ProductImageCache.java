package br.com.wdc.store.persistence.impl.repository;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import br.com.wdc.framework.commons.function.Registration;
import br.com.wdc.framework.commons.log.Log;

/**
 * The product images this instance already read, original and scaled, so that each is read from the database and
 * scaled once. It keeps at most {@value #MAX_SIZE}: past it, the one least recently used goes. A change of a product
 * drops its original and every size made of it.
 *
 * <p>
 * {@link ProductRepositoryImpl} fills it only on reads outside a transaction, which see committed data, and drops an
 * image after the commit of the transaction that changed it: dropping it earlier would let a read in between, which
 * still sees the old image, put it back. A delete of products drops the images of the products it took, by id, and an
 * image written to no product changes nothing.
 * </p>
 * <p>
 * The images changed here are told to whoever listens ({@link #onChanged}: the mesh between backend instances), and
 * the ones changed on another instance are dropped here with {@link #evict} and {@link #clear}, which tell no one.
 * </p>
 */
public final class ProductImageCache {

    private static final Log LOG = Log.getLogger(ProductImageCache.class);

    static final int MAX_SIZE = 200;

    // key: the product's id for the original, "id_size" for a scaled one (keyOf)
    private static final Map<String, byte[]> IMAGES = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f,
            true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
            return size() > MAX_SIZE;
        }
    });

    private static final CopyOnWriteArrayList<Consumer<Long>> LISTENERS = new CopyOnWriteArrayList<>();

    /**
     * Counts every drop. A read takes it before the database ({@link #generation}) and keeps what it read only if no
     * drop came meanwhile ({@link #put}): an image changed while it was being read — here or on another instance — is
     * not put back by the read that saw the old one.
     */
    private static final AtomicLong DROPS = new AtomicLong();

    private ProductImageCache() {
        // NOOP
    }

    /**
     * Calls {@code listener} after each image changed here, with the product's id, or {@code null} when every image
     * may have changed.
     */
    public static Registration onChanged(Consumer<Long> listener) {
        LISTENERS.add(listener);
        return () -> LISTENERS.remove(listener);
    }

    /** Drops the image of {@code productId}, changed on another instance. */
    public static void evict(Long productId) {
        synchronized (IMAGES) {
            DROPS.incrementAndGet();
            removeAll(productId);
        }
    }

    /** Drops every image. */
    public static void clear() {
        synchronized (IMAGES) {
            DROPS.incrementAndGet();
            IMAGES.clear();
        }
    }

    /** The image of {@code productId} kept: the original, or with {@code size} the one scaled to it. */
    static byte[] get(Long productId, Integer size) {
        return IMAGES.get(keyOf(productId, size));
    }

    private static String keyOf(Long productId, Integer size) {
        return size == null ? String.valueOf(productId) : productId + "_" + size;
    }

    /** Removes the original of {@code productId} and every size made of it; under the lock. */
    private static void removeAll(Long productId) {
        var original = String.valueOf(productId);
        var scaled = original + "_";
        IMAGES.keySet()
                .removeIf(key -> key.equals(original) || key.startsWith(scaled));
    }

    /** Taken before reading an image from the database, and given back to {@link #put}. */
    static long generation() {
        return DROPS.get();
    }

    /**
     * Keeps the image read (the original, or with {@code size} the one scaled to it), unless a drop came after
     * {@code generation}: then what was read may be the old one. The check and the put go under the lock the drops
     * take, so no old image is ever seen, not even for a moment.
     */
    static void put(Long productId, Integer size, byte[] image, long generation) {
        if (image == null) {
            return;
        }
        synchronized (IMAGES) {
            if (DROPS.get() == generation) {
                IMAGES.put(keyOf(productId, size), image);
            }
        }
    }

    /** The image of {@code productId} changed here. */
    static void changed(Long productId) {
        synchronized (IMAGES) {
            DROPS.incrementAndGet();
            removeAll(productId);
        }
        tell(productId);
    }

    /** Every image may have changed here. */
    static void changedAll() {
        synchronized (IMAGES) {
            DROPS.incrementAndGet();
            IMAGES.clear();
        }
        tell(null);
    }

    private static void tell(Long productId) {
        for (var listener : LISTENERS) {
            try {
                listener.accept(productId);
            } catch (RuntimeException e) {
                LOG.warn("An image change listener failed", e);
            }
        }
    }
}
