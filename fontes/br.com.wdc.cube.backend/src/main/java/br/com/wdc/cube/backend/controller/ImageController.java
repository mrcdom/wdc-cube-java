package br.com.wdc.cube.backend.controller;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;


import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiErrorBody;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.DatabaseOutage;
import br.com.wdc.framework.api.server.javalin.JavalinApiRoutes;
import br.com.wdc.framework.commons.lang.Spaces;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.serialization.JsonStreamWriter;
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
 * again on every use, with the {@code ETag} it holds — the image's digest, so it follows the image. The image comes
 * from the repository, original or scaled, whose cache keeps both and drops them once the image changes, here or on
 * another instance.
 * </p>
 * <p>
 * {@code 204} when the product has no image. A failure has its code, in an {@link ApiErrorBody}: {@code 400}
 * ({@code api.INVALID_INPUT}) when the address names no product number or the size is not a number, {@code 404}
 * ({@code api.NOT_FOUND}) when there is no such product, {@code 503} ({@code api.UNAVAILABLE}) when the database is out
 * of reach, {@code 500} ({@code api.INTERNAL}) otherwise.
 * </p>
 */
public class ImageController {

    private static final Log LOG = Log.getLogger(ImageController.class);

    public static final int MIN_SIZE = 16;
    public static final int MAX_SIZE = 1024;


    /** Where the images come from: the image of a product, scaled to a size or not, {@code null} when it has none. */
    @FunctionalInterface
    interface Images {
        /** @throws NotFoundException when there is no such product */
        byte[] of(long productId, Integer size);
    }

    private final Images images;

    ImageController(Images images) {
        this.images = images;
    }

    public static void configure(JavalinConfig config) {
        configure(config, (productId, size) -> ProductRepository.BEAN.get()
                .fetchImage(productId, size));
    }

    static void configure(JavalinConfig config, Images images) {
        var controller = new ImageController(images);
        for (var path : new String[] { "/image/product/{productId}.png", "/<context>/image/product/{productId}.png" }) {
            // answered as the API answers its own: its headers and its time, on every answer, a refusal included
            JavalinApiRoutes.beside(config, path);
            config.routes.get(path, controller::handle);
        }
    }

    protected void handle(Context ctx) {
        long productId;
        try {
            productId = Long.parseLong(Spaces.strip(ctx.pathParam("productId")));
        } catch (NumberFormatException e) {
            fail(ctx, new ApiException(Api.Error.INVALID_INPUT, "The address names no product number", Map.of()));
            return;
        }
        if (ctx.queryParams("size").size() > 1) {
            fail(ctx, new ApiException(Api.Error.INVALID_INPUT, "size is given more than once", Map.of()));
            return;
        }
        Integer size;
        try {
            size = sizeOf(ctx.queryParam("size"));
        } catch (NumberFormatException e) {
            fail(ctx, new ApiException(Api.Error.INVALID_INPUT, "size is not a number", Map.of()));
            return;
        }

        byte[] image;
        try {
            image = images.of(productId, size);
        } catch (NotFoundException noProduct) {
            fail(ctx, new ApiException(Api.Error.NOT_FOUND));
            return;
        } catch (RuntimeException caught) {
            if (DatabaseOutage.isOutage(caught)) {
                LOG.warn("Reading the image of product " + productId + ": the data is out of reach", caught);
                fail(ctx, new ApiException(Api.Error.UNAVAILABLE));
            } else {
                LOG.error("Reading the image of product " + productId, caught);
                fail(ctx, new ApiException(Api.Error.INTERNAL));
            }
            return;
        }

        if (image == null) {
            ctx.status(204);
            return;
        }

        var etag = etagOf(image);
        ctx.header("Cache-Control", "no-cache");
        ctx.header("ETag", etag);
        if (matches(ctx.header("If-None-Match"), etag)) {
            ctx.status(304);
            return;
        }
        ctx.contentType("image/png");
        // the server's answers are JSON by default, in UTF-8: bytes are bytes, with no charset
        ctx.res().setCharacterEncoding((String) null);
        ctx.result(image);
    }

    /** Answers {@code failure}'s status, with its code and text as an action's failure has them. */
    private static void fail(Context ctx, ApiException failure) {
        var out = new JsonStreamWriter();
        ApiErrorBody.CODEC.write(out, ApiErrorBody.of(failure));
        ctx.status(failure.error()
                .status());
        ctx.header("Cache-Control", "no-store");
        ctx.contentType("application/json");
        ctx.result(out.result());
    }

    /** The size asked for, brought into {@value #MIN_SIZE}..{@value #MAX_SIZE}; {@code null} when none. */
    private static Integer sizeOf(String size) {
        if (Spaces.isBlank(size)) {
            return null;
        }
        return Math.clamp(Integer.parseInt(Spaces.strip(size)), MIN_SIZE, MAX_SIZE);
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
}
