package br.com.wdc.cube.backend.controller;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;

import javax.imageio.ImageIO;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.wdc.cube.backend.BackendServer;
import br.com.wdc.store.domain.StoreConfig;
import br.com.wdc.store.domain.product.Product;
import br.com.wdc.store.domain.product.ProductCriteria;
import br.com.wdc.store.domain.product.ProductRepository;

/**
 * {@code GET /image/product/{productId}.png} as a browser uses it, from the whole backend: the image in the size a
 * screen asks for, and the headers a cache revalidates it with. Written through the server's repository: a new picture
 * reaches what it serves.
 */
public class ProductImageEndpointTest {

    @ClassRule
    public static TemporaryFolder workDir = new TemporaryFolder();

    private static BackendServer server;
    private static int port;

    @BeforeClass
    public static void startServer() throws Exception {
        System.setProperty("java.awt.headless", "true");
        var config = workDir.newFolder("config")
                .toPath();
        Files.writeString(config.resolve("application.toml"), """
                [database]
                url = "jdbc:h2:mem:product-image;DB_CLOSE_DELAY=-1"
                transaction = "non-jta"

                [security]
                jwt.secret = "product-image-test-secret-of-forty-bytes-long"
                """);
        StoreConfig.Internals.load(workDir.getRoot()
                .toPath());
        try (var socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        server = new BackendServer(port, false);
        server.start();
    }

    @AfterClass
    public static void stopServer() {
        if (server != null) {
            server.stop();
        }
    }

    // :: The size asked for

    @Test
    public void aSizeAskedFor_answersThePictureScaledToIt_keepingItsProportions() throws Exception {
        var id = productWith(png(200, 100));

        var small = get(id, "?size=50", null);
        assertEquals(200, small.statusCode());
        assertSize(50, 25, small.body());

        // the same again, now from what the server kept
        assertSize(50, 25, get(id, "?size=50", null).body());
    }

    @Test
    public void thePicture_isImagePng_withNoCharset() throws Exception {
        var id = productWith(png(64, 32));

        for (var query : new String[] { "", "?size=16" }) {
            var answer = get(id, query, null);
            assertEquals(query, 200, answer.statusCode());
            assertEquals(query, "image/png", answer.headers()
                    .firstValue("Content-Type")
                    .orElse(null));
            // answered beside the API, with its time
            assertTrue(query, answer.headers()
                    .firstValue("Server-Timing")
                    .orElse("")
                    .startsWith("total;dur="));
        }
    }

    @Test
    public void theFullPicture_isStillServed_afterAScaledOneWasAsked() throws Exception {
        var original = png(200, 100);
        var id = productWith(original);

        assertSize(50, 25, get(id, "?size=50", null).body());
        assertArrayEquals("without a size: the picture as it was stored", original, get(id, "", null).body());
        assertSize(100, 50, get(id, "?size=100", null).body());
        assertArrayEquals(original, get(id, "", null).body());
    }

    @Test
    public void aPicture_isNeverEnlarged() throws Exception {
        var original = png(64, 32);
        var id = productWith(original);

        assertArrayEquals("larger than the picture", original, get(id, "?size=65", null).body());
        assertArrayEquals("exactly its larger side: nothing to scale", original, get(id, "?size=64", null).body());
        assertSize(63, 31, get(id, "?size=63", null).body());
    }

    @Test
    public void theSizeAskedFor_isHeldBetween16And1024() throws Exception {
        var small = productWith(png(64, 32));
        assertSize(16, 8, get(small, "?size=1", null).body());
        assertSize(16, 8, get(small, "?size=-300", null).body());

        var wide = productWith(png(2048, 4));
        assertSize(1024, 2, get(wide, "?size=5000", null).body());
    }

    @Test
    public void aThinPicture_keepsAtLeastOnePixelOnItsShortSide() throws Exception {
        var id = productWith(png(512, 2));
        assertSize(16, 1, get(id, "?size=16", null).body());
    }

    @Test
    public void aSizeThatIsNoNumber_isRefused_withItsCode() throws Exception {
        var id = productWith(png(64, 32));

        var answer = get(id, "?size=small", null);
        assertEquals(400, answer.statusCode());
        var body = new String(answer.body(), StandardCharsets.UTF_8);
        assertTrue(body, body.contains("\"code\":\"api.INVALID_INPUT\""));
        // no size at all is the full picture
        assertEquals(200, get(id, "?size=", null).statusCode());
    }

    @Test
    public void bytesThatAreNoPicture_areServedAsTheyAre_whateverTheSize() throws Exception {
        var bytes = new byte[40];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) (i * 7);
        }
        var id = productWith(bytes);

        var answer = get(id, "?size=32", null);
        assertEquals(200, answer.statusCode());
        assertArrayEquals(bytes, answer.body());
    }

    @Test
    public void aProductWithoutAPicture_answers204_alsoWhenASizeIsAsked() throws Exception {
        var id = productWith(null);

        assertEquals(204, get(id, "", null).statusCode());
        assertEquals(204, get(id, "?size=64", null).statusCode());
    }

    @Test
    public void aProductThatDoesNotExist_is404_andAKeyThatIsNoNumber_is400_withOrWithoutASize() throws Exception {
        var none = String.valueOf(Long.MAX_VALUE);
        assertEquals(404, get(none, "", null).statusCode());
        assertEquals(404, get(none, "?size=64", null).statusCode());
        assertEquals(400, get("abc", "", null).statusCode());
        assertEquals(400, get("abc", "?size=64", null).statusCode());
    }

    @Test
    public void aNewPicture_replacesTheScaledOnesToo() throws Exception {
        var id = productWith(png(200, 100));
        assertSize(50, 25, get(id, "?size=50", null).body());
        assertSize(100, 50, get(id, "?size=100", null).body());

        // another shape, so that a scaled copy of the old one left behind would show
        var replacement = png(100, 200);
        assertTrue(repository().updateImage(Long.valueOf(id), replacement));

        assertSize(25, 50, get(id, "?size=50", null).body());
        assertSize(50, 100, get(id, "?size=100", null).body());
        assertArrayEquals(replacement, get(id, "", null).body());
    }

    @Test
    public void aNewPictureOfOneProduct_leavesTheOthersAsTheyWere() throws Exception {
        var one = productWith(png(200, 100));
        var originalOfOther = png(100, 50);
        var other = productWith(originalOfOther);
        assertSize(50, 25, get(one, "?size=50", null).body());
        assertSize(50, 25, get(other, "?size=50", null).body());

        assertTrue(repository().updateImage(Long.valueOf(one), png(100, 200)));

        assertSize(50, 25, get(other, "?size=50", null).body());
        assertArrayEquals(originalOfOther, get(other, "", null).body());
    }

    // :: Revalidation

    @Test
    public void theETag_isTheStartOfThePicturesSha256_inHex_quoted() throws Exception {
        // bytes with the high bit set and bytes below 16: each one is two hex digits
        var bytes = new byte[64];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) (i * 37 + 200);
        }
        var id = productWith(bytes);

        var digest = MessageDigest.getInstance("SHA-256")
                .digest(bytes);
        var expected = "\"" + HexFormat.of()
                .formatHex(digest, 0, 16) + "\"";

        var answer = get(id, "", null);
        assertEquals(expected, answer.headers()
                .firstValue("ETag")
                .orElse(null));
        assertEquals("no-cache", answer.headers()
                .firstValue("Cache-Control")
                .orElse(null));
    }

    @Test
    public void aScaledPicture_hasAnETagOfItsOwn() throws Exception {
        var id = productWith(png(200, 100));

        var full = get(id, "", null).headers()
                .firstValue("ETag")
                .orElse(null);
        var scaled = get(id, "?size=50", null).headers()
                .firstValue("ETag")
                .orElse(null);
        assertNotNull(full);
        assertNotNull(scaled);
        assertNotEquals(full, scaled);
        assertEquals(304, get(id, "?size=50", scaled).statusCode());
        assertEquals("the full picture's tag is not the scaled one's", 200, get(id, "?size=50", full).statusCode());
    }

    @Test
    public void ifNoneMatch_takesAListOfTags_andA304CarriesTheTagAndNoBody() throws Exception {
        var id = productWith(new byte[] { 5, 6, 7, 8 });
        var etag = get(id, "", null).headers()
                .firstValue("ETag")
                .orElse(null);
        assertNotNull(etag);

        var revalidated = get(id, "", "\"0000\" ,  " + etag);
        assertEquals(304, revalidated.statusCode());
        assertEquals(0, revalidated.body().length);
        assertEquals(etag, revalidated.headers()
                .firstValue("ETag")
                .orElse(null));
        assertEquals("no-cache", revalidated.headers()
                .firstValue("Cache-Control")
                .orElse(null));

        // a tag that only contains, or is contained in, the picture's is another tag
        var inner = etag.substring(1, etag.length() - 1);
        assertEquals(200, get(id, "", "\"0000\", \"" + inner.substring(0, inner.length() - 1) + "\"").statusCode());
        assertEquals("without its quotes", 200, get(id, "", inner).statusCode());
    }

    @Test
    public void theImageOfADeletedProduct_isGoneWithIt() throws Exception {
        var id = productWith(png(8, 8));
        // served once, in two sizes: this instance keeps them
        assertEquals(200, get(id, "", null).statusCode());
        assertEquals(200, get(id, "?size=4", null).statusCode());

        assertEquals(1, repository().delete(new ProductCriteria().withProductId(Long.valueOf(id))));

        // the route is public: what was deleted must not keep being served to anyone who asks
        assertEquals(404, get(id, "", null).statusCode());
        assertEquals(404, get(id, "?size=4", null).statusCode());
    }

    // :: Support

    private static ProductRepository repository() {
        return ProductRepository.BEAN.get();
    }

    /** A new product, its key the server's, with {@code image}, or without one. */
    private static String productWith(byte[] image) {
        var product = new Product().withName("Pictured")
                .withPrice(9.75)
                .withDescription("d");
        assertTrue(repository().insert(product));
        if (image != null) {
            assertTrue(repository().updateImage(product.id(), image));
        }
        return String.valueOf(product.id());
    }

    private static HttpResponse<byte[]> get(String productId, String query, String ifNoneMatch) throws Exception {
        var request = HttpRequest
                .newBuilder(URI.create("http://127.0.0.1:" + port + "/image/product/" + productId + ".png" + query));
        if (ifNoneMatch != null) {
            request.header("If-None-Match", ifNoneMatch);
        }
        try (var http = HttpClient.newHttpClient()) {
            return http.send(request.GET()
                    .build(), HttpResponse.BodyHandlers.ofByteArray());
        }
    }

    /** An opaque PNG: scaled, the server writes one of its own, so a scaled answer is never these bytes. */
    private static byte[] png(int width, int height) throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                image.setRGB(x, y, (x * 31 + y * 17) & 0xffffff);
            }
        }
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "PNG", out);
        return out.toByteArray();
    }

    private static void assertSize(int width, int height, byte[] bytes) throws IOException {
        var image = ImageIO.read(new ByteArrayInputStream(bytes));
        assertNotNull("the answer is an image", image);
        assertEquals("width", width, image.getWidth());
        assertEquals("height", height, image.getHeight());
    }
}
