package br.com.wdc.framework.api.server.javalin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.After;
import org.junit.Test;

import io.javalin.Javalin;

/**
 * CORS: an origin allowed gets the headers that let its page read the response; one not allowed gets none — the
 * browser then keeps the response from the page — but is not refused, so a request that is not a browser's reading
 * across origins still works. A request from the server's own origin is no cross-origin request.
 */
public class CorsTest {

    private static final List<String> HOSTS = List.of("tauri://localhost", "https://store.example.com",
            "http://localhost:8080", "*.example.org", "shop.example.net");

    private Javalin app;

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    // :: which origins

    @Test
    public void allowsTheListedOrigins() {
        assertTrue(Cors.allows("https://store.example.com", HOSTS));
        assertTrue(Cors.allows("HTTPS://Store.Example.com", HOSTS));
        assertTrue(Cors.allows("http://localhost:8080", HOSTS));
        assertTrue(Cors.allows("tauri://localhost", HOSTS));
        assertTrue("a host without a scheme means https", Cors.allows("https://shop.example.net", HOSTS));
        assertTrue("*. allows the subdomains", Cors.allows("https://a.b.example.org", HOSTS));
    }

    @Test
    public void refusesTheOthers() {
        assertFalse(Cors.allows("http://store.example.com", HOSTS));
        assertFalse(Cors.allows("https://store.example.com:8443", HOSTS));
        assertFalse(Cors.allows("http://localhost:3000", HOSTS));
        assertFalse(Cors.allows("http://shop.example.net", HOSTS));
        assertFalse("the domain itself is not its subdomain", Cors.allows("https://example.org", HOSTS));
        assertFalse(Cors.allows("https://evilexample.org", HOSTS));
        assertFalse(Cors.allows("null", HOSTS));
        assertFalse(Cors.allows(null, HOSTS));
    }

    @Test
    public void anOrigin_isComparedByItsParts_theDefaultPortFilledIn() {
        assertTrue(Cors.allows("https://store.example.com:443", HOSTS));
        assertTrue(Cors.allows("https://store.example.com", List.of("https://store.example.com:443")));
        assertTrue(Cors.allows("http://shop.example.net", List.of("http://shop.example.net:80")));
        assertTrue("*. on the default port, written or not", Cors.allows("https://a.example.org:443", HOSTS));
        assertFalse(Cors.allows("https://store.example.com:80", List.of("https://store.example.com")));
    }

    @Test
    public void theServersOwnOrigin_isNamedByItsHost() {
        assertTrue(Cors.isSameOrigin("http://localhost:18080", "localhost:18080"));
        assertTrue(Cors.isSameOrigin("https://store.example.com", "store.example.com"));
        assertTrue(Cors.isSameOrigin("https://store.example.com", "Store.Example.com:443"));
        assertTrue(Cors.isSameOrigin("http://store.example.com:80", "store.example.com"));
        assertTrue(Cors.isSameOrigin("http://[::1]:8080", "[::1]:8080"));

        assertFalse(Cors.isSameOrigin("http://localhost:3000", "localhost:18080"));
        assertFalse(Cors.isSameOrigin("http://evil.example.com:18080", "localhost:18080"));
        assertFalse(Cors.isSameOrigin("https://store.example.com", "store.example.com:80"));
        assertFalse(Cors.isSameOrigin("null", "localhost:18080"));
        assertFalse(Cors.isSameOrigin("tauri://localhost", "localhost"));
        assertFalse(Cors.isSameOrigin(null, "localhost:18080"));
        assertFalse(Cors.isSameOrigin("http://localhost:18080", null));
    }

    // :: over HTTP

    /** Its own pages call it from wherever it is reached: not listed, and no CORS headers, which they do not need. */
    @Test
    public void aRequestFromTheServersOwnOrigin_isNoCorsRequest() throws Exception {
        var port = start(new CorsSettings(false, HOSTS, true));

        var response = get(port, "http://127.0.0.1:" + port);

        assertEquals(200, response.statusCode());
        assertEquals("pong", response.body());
        assertEquals(null, header(response, "Access-Control-Allow-Origin"));
        assertEquals("Origin", header(response, "Vary"));
    }

    @Test
    public void anAllowedOrigin_getsTheHeaders() throws Exception {
        var port = start(new CorsSettings(false, HOSTS, true));

        var response = get(port, "https://store.example.com");

        assertEquals(200, response.statusCode());
        assertEquals("https://store.example.com", header(response, "Access-Control-Allow-Origin"));
        assertEquals("true", header(response, "Access-Control-Allow-Credentials"));
    }

    /** Not a 400: the request is served, without the headers that would let a page of that origin read it. */
    @Test
    public void anOriginNotAllowed_isServedWithoutTheHeaders() throws Exception {
        var port = start(new CorsSettings(false, HOSTS, true));

        var response = get(port, "https://evil.example.com");

        assertEquals(200, response.statusCode());
        assertEquals("pong", response.body());
        assertEquals(null, header(response, "Access-Control-Allow-Origin"));
    }

    @Test
    public void thePreflightOfAnAllowedOrigin_isAnswered() throws Exception {
        var port = start(new CorsSettings(false, HOSTS, true));

        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/ping"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", "https://store.example.com")
                .header("Access-Control-Request-Method", "PUT")
                .header("Access-Control-Request-Headers", "authorization, x-tx-id")
                .build();
        HttpResponse<String> response;
        try (var http = HttpClient.newHttpClient()) {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        }

        assertTrue(String.valueOf(response.statusCode()), response.statusCode() / 100 == 2);
        assertEquals("https://store.example.com", header(response, "Access-Control-Allow-Origin"));
        assertTrue(header(response, "Access-Control-Allow-Methods").contains("PUT"));
        assertEquals("authorization, x-tx-id", header(response, "Access-Control-Allow-Headers"));
    }

    /** Answered before any other handler, so it carries none of the headers of the API's answers. */
    @Test
    public void aPreflight_isCorsToAnswer_beforeTheApi() throws Exception {
        app = Javalin.create(config -> {
            new Cors(new CorsSettings(true, List.of(), false)).configure(config);
            JavalinApiRoutes.beside(config, "/api/*");
            config.routes.get("/api/ping", ctx -> ctx.result("pong"));
        })
                .start("127.0.0.1", 0);
        var address = URI.create("http://127.0.0.1:" + app.port() + "/api/ping");
        try (var http = HttpClient.newHttpClient()) {
            var preflight = http.send(HttpRequest.newBuilder(address)
                    .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                    .header("Origin", "https://app.example.com")
                    .header("Access-Control-Request-Method", "GET")
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(204, preflight.statusCode());
            assertEquals("*", header(preflight, "Access-Control-Allow-Origin"));
            assertEquals(null, header(preflight, "X-Frame-Options"));

            var answer = http.send(HttpRequest.newBuilder(address)
                    .header("Origin", "https://app.example.com")
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertEquals("DENY", header(answer, "X-Frame-Options"));
        }
    }

    @Test
    public void allowAll_letsAnyOriginRead_withoutCredentials() throws Exception {
        var port = start(new CorsSettings(true, List.of(), false));

        var response = get(port, "https://anywhere.example.com");

        assertEquals("*", header(response, "Access-Control-Allow-Origin"));
        assertEquals(null, header(response, "Access-Control-Allow-Credentials"));
        assertEquals("Server-Timing", header(response, "Access-Control-Expose-Headers"));
    }

    @Test
    public void allowAll_withCredentials_isRefused() {
        assertThrows(IllegalArgumentException.class, () -> new CorsSettings(true, List.of(), true));
    }

    /** A wildcard is for https, at its default port: any other stops the start, saying why. */
    @Test
    public void anInvalidWildcard_isRefusedAtTheStart_withTheReason() {
        for (var invalid : new String[] { "http://*.example.org", "https://*.example.org:443", "*.example.org:8443",
                "*.", "*.example.org/shop", "shop.*.example.org", "*" }) {
            var refused = assertThrows(invalid, IllegalArgumentException.class,
                    () -> new CorsSettings(false, List.of(invalid), true));
            assertTrue(refused.getMessage(), refused.getMessage()
                    .contains("a wildcard is only for https, with no port written"));
        }
        // the two ways to write one, both read the same
        var written = List.of("https://*.example.org");
        new CorsSettings(false, written, true);
        assertTrue(Cors.allows("https://a.example.org", written));
        assertFalse(Cors.allows("http://a.example.org", written));
        assertFalse(Cors.allows("https://a.example.org:8443", written));
    }

    /** An entry that is no origin stops the start, rather than being left out in silence. */
    @Test
    public void anEntryThatIsNoOrigin_isRefusedAtTheStart() {
        for (var invalid : new String[] { "https://shop.example.org/", "https://shop.example.org/app",
                "https://user@shop.example.org", "shop example.org", "https://shop.example.org?x=1", "", "://" }) {
            var refused = assertThrows(invalid, IllegalArgumentException.class,
                    () -> new CorsSettings(false, List.of(invalid), true));
            assertTrue(refused.getMessage(), refused.getMessage()
                    .contains("Not a valid origin"));
        }
        // the forms the class reads
        new CorsSettings(false, List.of("https://shop.example.org", "shop.example.org:8443", "http://localhost:8080",
                "tauri://localhost"), true);
    }

    // -------------------------------------------------------------------------

    @Test
    public void everyAnswer_variesByOrigin_whenThePolicyIsNotStar_withOrWithoutOne_andAddsToAVaryAlreadyThere()
            throws Exception {
        var cors = new Cors(new CorsSettings(false, HOSTS, true));
        app = Javalin.create(config -> {
            cors.configure(config);
            config.routes.get("/ping", ctx -> ctx.result("pong"));
            config.routes.get("/encoded", ctx -> {
                Cors.addVary(ctx, "Accept-Encoding");
                ctx.result("pong");
            });
        });
        app.start("127.0.0.1", 0);
        var port = app.port();

        assertEquals("Origin", header(get(port, "https://store.example.com"), "Vary"));
        assertEquals("a refused origin too", "Origin", header(get(port, "https://evil.example.com"), "Vary"));
        var none = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/ping"))
                .build();
        var encoded = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/encoded"))
                .build();
        try (var http = HttpClient.newHttpClient()) {
            assertEquals("no Origin at all", "Origin",
                    header(http.send(none, HttpResponse.BodyHandlers.ofString()), "Vary"));
            assertEquals("Origin, Accept-Encoding",
                    header(http.send(encoded, HttpResponse.BodyHandlers.ofString()), "Vary"));
        }
    }

    @Test
    public void allowAll_doesNotVary() throws Exception {
        var port = start(new CorsSettings(true, List.of(), false));
        assertEquals(null, header(get(port, "https://anywhere.example.com"), "Vary"));
    }

    private int start(CorsSettings settings) {
        var cors = new Cors(settings);
        app = Javalin.create(config -> {
            cors.configure(config);
            config.routes.get("/ping", ctx -> ctx.result("pong"));
        });
        app.start("127.0.0.1", 0);
        return app.port();
    }

    private static HttpResponse<String> get(int port, String origin) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/ping"))
                .header("Origin", origin)
                .build();
        try (var http = HttpClient.newHttpClient()) {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static String header(HttpResponse<?> response, String name) {
        return response.headers()
                .firstValue(name)
                .orElse(null);
    }
}
