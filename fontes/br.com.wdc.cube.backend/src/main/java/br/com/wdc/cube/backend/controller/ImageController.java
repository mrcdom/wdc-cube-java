package br.com.wdc.cube.backend.controller;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.imageio.ImageIO;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.domain.exception.NotFoundException;
import br.com.wdc.store.domain.product.ProductRepository;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;

/**
 * A product's image, for a page to show: {@code GET /image/product/{productId}.png} (and under a frontend's context,
 * {@code /<context>/image/product/{productId}.png}), public. It is not an action: a page points an {@code <img>} at
 * it, and what an image needs — its own content type, {@code ETag} and {@code 304}, a size to scale it to
 * ({@code ?size=}, {@value #MIN_SIZE} to {@value #MAX_SIZE} pixels on the longer side; a number outside is brought to
 * the nearest end) — is HTTP's, not an action's.
 *
 * <p>
 * The address stays when the image changes: the browser keeps the image ({@code Cache-Control: no-cache}) but asks
 * again on every use, with the {@code ETag} it holds — the image's digest, so it follows the image. The original comes
 * from the repository, whose cache drops an image once it changes, here or on another instance; a scaled one is kept
 * here by the digest of the original it came from, so an image that changed is scaled again.
 * </p>
 * <p>
 * {@code 204} when the product has no image, {@code 404} when there is no such product, {@code 400} when the address
 * names no product number or the size is not a number.
 * </p>
 */
public class ImageController {

    private static final Log LOG = Log.getLogger(ImageController.class);

    public static final int MIN_SIZE = 16;
    public static final int MAX_SIZE = 1024;

    /** The scaled images kept: past it, the one least recently used goes. */
    static final int SCALED_KEPT = 200;

    /** Where the originals come from: the image of a product, {@code null} when it has none. */
    @FunctionalInterface
    interface Images {
        /** @throws NotFoundException when there is no such product */
        byte[] of(long productId);
    }

    /** An image as served: its bytes and its {@code ETag}. */
    private record Served(byte[] bytes, String etag) {
    }

    private final Images images;

    private final Map<String, Served> scaled = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Served> eldest) {
            return size() > SCALED_KEPT;
        }
    });

    ImageController(Images images) {
        this.images = images;
    }

    public static void configure(JavalinConfig config) {
        configure(config, productId -> ProductRepository.BEAN.get()
                .fetchImage(productId));
    }

    static void configure(JavalinConfig config, Images images) {
        var controller = new ImageController(images);
        config.routes.get("/image/product/{productId}.png", controller::handle);
        config.routes.get("/<context>/image/product/{productId}.png", controller::handle);
    }

    protected void handle(Context ctx) {
        long productId;
        Integer size;
        try {
            productId = Long.parseLong(ctx.pathParam("productId"));
            size = sizeOf(ctx.queryParam("size"));
        } catch (NumberFormatException e) {
            ctx.status(400);
            return;
        }

        byte[] original;
        try {
            original = images.of(productId);
        } catch (NotFoundException noProduct) {
            ctx.status(404);
            return;
        } catch (RuntimeException caught) {
            LOG.error("Reading the image of product " + productId, caught);
            ctx.status(500);
            return;
        }

        if (original == null) {
            ctx.status(204);
            return;
        }

        var served = size == null ? new Served(original, etagOf(original)) : scaledOf(original, size);
        ctx.header("Cache-Control", "no-cache");
        ctx.header("ETag", served.etag());
        if (matches(ctx.header("If-None-Match"), served.etag())) {
            ctx.status(304);
            return;
        }
        ctx.contentType("image/png");
        ctx.result(served.bytes());
    }

    /** The size asked for, brought into {@value #MIN_SIZE}..{@value #MAX_SIZE}; {@code null} when none. */
    private static Integer sizeOf(String size) {
        if (size == null || size.isBlank()) {
            return null;
        }
        return Math.clamp(Integer.parseInt(size.trim()), MIN_SIZE, MAX_SIZE);
    }

    /** Whether the {@code If-None-Match} sent names the current {@code ETag}. */
    private static boolean matches(String ifNoneMatch, String etag) {
        if (ifNoneMatch == null) {
            return false;
        }
        for (var held : ifNoneMatch.split(",")) {
            if (held.trim()
                    .equals(etag)) {
                return true;
            }
        }
        return false;
    }

    private Served scaledOf(byte[] original, int size) {
        var key = etagOf(original) + "_" + size;
        var kept = scaled.get(key);
        if (kept != null) {
            return kept;
        }
        var bytes = scale(original, size);
        var served = new Served(bytes, etagOf(bytes));
        scaled.put(key, served);
        return served;
    }

    /** The first 16 bytes of the SHA-256 of the image, in hex, quoted. */
    static String etagOf(byte[] bytes) {
        try {
            var digest = MessageDigest.getInstance("SHA-256")
                    .digest(bytes);
            return "\"" + HexFormat.of()
                    .formatHex(digest, 0, 16) + "\"";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing", e);
        }
    }

    /**
     * The image scaled to {@code targetSize} pixels on its longer side, as PNG. One already that small, or that is not
     * an image ImageIO reads, is served as it is.
     */
    static byte[] scale(byte[] original, int targetSize) {
        BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(original));
        } catch (IOException e) {
            return original;
        }
        if (image == null) {
            return original;
        }
        int width = image.getWidth();
        int height = image.getHeight();
        double scale = (double) targetSize / Math.max(width, height);
        if (scale >= 1.0) {
            return original;
        }
        int newWidth = Math.max(1, (int) (width * scale));
        int newHeight = Math.max(1, (int) (height * scale));
        var resized = new BufferedImage(newWidth, newHeight, BufferedImage.TYPE_INT_ARGB);
        var g = resized.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(image, 0, 0, newWidth, newHeight, null);
        } finally {
            g.dispose();
        }
        var out = new ByteArrayOutputStream();
        try {
            ImageIO.write(resized, "PNG", out);
        } catch (IOException e) {
            throw new IllegalStateException("Writing a scaled image", e);
        }
        return out.toByteArray();
    }
}
