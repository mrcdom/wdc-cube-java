package br.com.wdc.cube.backend.controller;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;

import javax.imageio.ImageIO;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import br.com.wdc.framework.domain.exception.NotFoundException;
import br.com.wdc.store.persistence.impl.repository.ProductImageScaling;
import br.com.wdc.framework.api.ApiErrorBody;
import br.com.wdc.framework.commons.serialization.JsonStreamReader;
import io.javalin.Javalin;

/**
 * A product's image over HTTP: the PNG with its {@code ETag}, {@code 304} to a client that holds the current one, a
 * new {@code ETag} once the image changes, scaled when asked ({@code ?size=}); {@code 204} for a product without an
 * image, {@code 404} for no product, {@code 400} for an address that names no number.
 */
public class ImageControllerTest {

    /** The products: 1 has a 200×100 image, 2 has none; any other does not exist. */
    private final Map<Long, byte[]> images = new HashMap<>();

    private Javalin app;
    private int port;

    @BeforeClass
    public static void headless() {
        System.setProperty("java.awt.headless", "true");
    }

    @Before
    public void start() throws Exception {
        images.put(1L, png(200, 100));
        images.put(2L, null);
        app = Javalin.create(config -> ImageController.configure(config, (productId, size) -> {
            if (productId == 9L) {
                throw new IllegalStateException("the data", new java.sql.SQLTransientConnectionException("down",
                        "08001"));
            }
            if (productId == 10L) {
                throw new IllegalStateException("a bug");
            }
            if (!images.containsKey(productId)) {
                throw new NotFoundException("Product not found: " + productId);
            }
            var image = images.get(productId);
            return image == null || size == null ? image : ProductImageScaling.scaled(image, size);
        }));
        app.start("127.0.0.1", 0);
        port = app.port();
    }

    @After
    public void stop() {
        app.stop();
    }

    // :: the image

    @Test
    public void anImage_isServedAsPng_withItsETag_revalidatedOnEveryUse() throws Exception {
        var response = get("/image/product/1.png", null);

        assertEquals(200, response.statusCode());
        assertEquals("image/png", header(response, "Content-Type"));
        assertEquals("no-cache", header(response, "Cache-Control"));
        assertArrayEquals(images.get(1L), response.body());
        assertEquals(ImageController.etagOf(images.get(1L)), header(response, "ETag"));
    }

    @Test
    public void everyAnswer_carriesTheHeadersOfTheApi_aRefusalToo() throws Exception {
        for (var path : new String[] { "/image/product/1.png", "/image/product/x.png" }) {
            var response = get(path, null);
            assertEquals(path, "nosniff", header(response, "X-Content-Type-Options"));
            assertEquals(path, "DENY", header(response, "X-Frame-Options"));
            assertEquals(path, "no-referrer", header(response, "Referrer-Policy"));
        }
    }

    @Test
    public void underAFrontendsContext_too() throws Exception {
        var response = get("/react/image/product/1.png", null);

        assertEquals(200, response.statusCode());
        assertArrayEquals(images.get(1L), response.body());
    }

    @Test
    public void theCurrentETag_getsA304_withoutTheImage() throws Exception {
        var etag = header(get("/image/product/1.png", null), "ETag");

        var response = get("/image/product/1.png", "\"other\", " + etag);

        assertEquals(304, response.statusCode());
        assertEquals(0, response.body().length);
        assertEquals(etag, header(response, "ETag"));
    }

    @Test
    public void aChangedImage_hasAnotherETag_andTheOldOneGetsTheNewImage() throws Exception {
        var old = header(get("/image/product/1.png", null), "ETag");
        var oldScaled = header(get("/image/product/1.png?size=50", null), "ETag");
        images.put(1L, png(300, 300));

        var response = get("/image/product/1.png", old);
        var scaled = get("/image/product/1.png?size=50", oldScaled);

        assertEquals(200, response.statusCode());
        assertNotEquals(old, header(response, "ETag"));
        assertArrayEquals(images.get(1L), response.body());
        assertEquals("scaled again from the new image", 200, scaled.statusCode());
        assertEquals(50, read(scaled.body()).getHeight());
    }

    // :: scaled

    @Test
    public void aSize_scalesTheLongerSide_keepingTheProportion() throws Exception {
        var response = get("/image/product/1.png?size=50", null);

        assertEquals(200, response.statusCode());
        var image = read(response.body());
        assertEquals(50, image.getWidth());
        assertEquals(25, image.getHeight());
        assertEquals(ImageController.etagOf(response.body()), header(response, "ETag"));
        assertEquals(304, get("/image/product/1.png?size=50", header(response, "ETag")).statusCode());
    }

    @Test
    public void aSizeOutsideTheRange_isBroughtToItsEnd() throws Exception {
        var small = read(get("/image/product/1.png?size=1", null).body());
        assertEquals(ImageController.MIN_SIZE, small.getWidth());

        var large = get("/image/product/1.png?size=99999", null);
        assertArrayEquals("no larger than it is", images.get(1L), large.body());
    }

    @Test
    public void theNumbers_areReadWithoutTheSpaceAroundThem_aNoBreakSpaceIncluded() throws Exception {
        var response = get("/image/product/%201%C2%A0.png?size=%C2%A050", null);
        assertEquals(200, response.statusCode());
        assertEquals(header(get("/image/product/1.png?size=50", null), "ETag"), header(response, "ETag"));
    }

    // :: no image

    @Test
    public void aProductWithoutAnImage_is204() throws Exception {
        assertEquals(204, get("/image/product/2.png", null).statusCode());
    }

    @Test
    public void noSuchProduct_is404_withItsCode() throws Exception {
        assertFailure(get("/image/product/3.png", null), 404, "api.NOT_FOUND");
    }

    @Test
    public void anAddressWithoutANumber_is400_withItsCode() throws Exception {
        assertFailure(get("/image/product/abc.png", null), 400, "api.INVALID_INPUT");
        assertFailure(get("/image/product/1.png?size=big", null), 400, "api.INVALID_INPUT");
        assertFailure(get("/image/product/1.png?size=50&size=100", null), 400, "api.INVALID_INPUT");
    }

    @Test
    public void theDatabaseOut_is503_andAnythingElse500_eachWithItsCode() throws Exception {
        assertFailure(get("/image/product/9.png", null), 503, "api.UNAVAILABLE");
        assertFailure(get("/image/product/10.png", null), 500, "api.INTERNAL");
    }

    private static void assertFailure(HttpResponse<byte[]> response, int status, String code) {
        assertEquals(status, response.statusCode());
        assertEquals("application/json", header(response, "Content-Type"));
        var body = ApiErrorBody.CODEC.read(new JsonStreamReader(new String(response.body(),
                java.nio.charset.StandardCharsets.UTF_8)));
        assertEquals(code, body.code());
    }

    // -------------------------------------------------------------------------

    private HttpResponse<byte[]> get(String path, String ifNoneMatch) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (ifNoneMatch != null) {
            request.header("If-None-Match", ifNoneMatch);
        }
        try (var http = HttpClient.newHttpClient()) {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        }
    }

    private static String header(HttpResponse<?> response, String name) {
        return response.headers()
                .firstValue(name)
                .orElse(null);
    }

    private static byte[] png(int width, int height) throws Exception {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width == height ? 0xff00ff00 : 0xffff0000);
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "PNG", out);
        return out.toByteArray();
    }

    private static BufferedImage read(byte[] png) throws Exception {
        var image = ImageIO.read(new ByteArrayInputStream(png));
        assertNotNull("a PNG", image);
        assertTrue(image.getWidth() > 0);
        return image;
    }
}
