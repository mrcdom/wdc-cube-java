package br.com.wdc.cube.backend.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import io.javalin.Javalin;

/**
 * The web cache fetches only from the hosts it is given: another host, and a path with a dot segment, are {@code 404}
 * and fetch nothing; a redirect is followed to a listed host alone, and the answer is kept on disk.
 */
public class WebCacheControllerTest {

    /** What the network answers, by address; anything else is {@code 404}. */
    private final Map<String, WebCacheController.Fetched> answers = new HashMap<>();
    private final List<URI> fetched = new CopyOnWriteArrayList<>();

    private Path cacheDir;
    private Javalin app;
    private int port;

    @Before
    public void start() throws Exception {
        cacheDir = Files.createTempDirectory("web-cache-test");
        var controller = new WebCacheController(cacheDir, List.of("cdn.example.com", "fonts.example.com"), uri -> {
            fetched.add(uri);
            var answer = answers.get(uri.toString());
            return answer != null ? answer : new WebCacheController.Fetched(404, null, empty());
        });
        app = Javalin.create(config -> WebCacheController.configure(config, controller));
        app.start("127.0.0.1", 0);
        port = app.port();
    }

    @After
    public void stop() throws Exception {
        app.stop();
        try (var files = Files.walk(cacheDir)) {
            files.sorted(java.util.Comparator.reverseOrder())
                    .forEach(path -> path.toFile()
                            .delete());
        }
    }

    @Test
    public void aListedHost_isFetchedOnce_andKept() throws Exception {
        answers.put("https://cdn.example.com/lib/a.js", ok("let a = 1;"));

        var first = get("/web-cache/cdn.example.com/lib/a.js");
        var second = get("/web-cache/cdn.example.com/lib/a.js");

        assertEquals(200, first.statusCode());
        assertEquals("let a = 1;", first.body());
        assertEquals("let a = 1;", second.body());
        assertEquals(1, fetched.size());
        assertTrue(Files.exists(cacheDir.resolve("cdn.example.com/lib/a.js")));
    }

    @Test
    public void aHostOffTheList_isNotFound_andNothingIsFetched() throws Exception {
        var response = get("/web-cache/169.254.169.254/latest/meta-data/iam.js");

        assertEquals(404, response.statusCode());
        assertTrue(fetched.isEmpty());
    }

    @Test
    public void aPathWithADotSegment_isNotFound_andNothingIsFetched() throws Exception {
        assertEquals(404, get("/web-cache/cdn.example.com/lib/%2e%2e/x.js").statusCode());
        assertEquals(404, get("/web-cache/cdn.example.com/./x.js").statusCode());
        assertTrue(fetched.isEmpty());
        assertTrue(WebCacheController.hasDotSegment("a/../b"));
        assertFalse(WebCacheController.hasDotSegment("a/..b/c.js"));
    }

    @Test
    public void aRedirectToAListedHost_isFollowed() throws Exception {
        answers.put("https://fonts.example.com/css", redirect("https://cdn.example.com/f.css"));
        answers.put("https://cdn.example.com/f.css", ok("body {}"));

        var response = get("/web-cache/fonts.example.com/css");

        assertEquals(200, response.statusCode());
        assertEquals("body {}", response.body());
    }

    @Test
    public void aRedirectOffTheList_isNotFollowed() throws Exception {
        answers.put("https://cdn.example.com/lib/b.js", redirect("https://internal.example.net/secret.js"));

        var response = get("/web-cache/cdn.example.com/lib/b.js");

        assertEquals(502, response.statusCode());
        assertEquals(List.of(URI.create("https://cdn.example.com/lib/b.js")), fetched);
        assertFalse(Files.exists(cacheDir.resolve("cdn.example.com/lib/b.js")));
    }

    @Test
    public void redirectsInALoop_stopAfterTheirLimit() throws Exception {
        answers.put("https://cdn.example.com/loop.js", redirect("/loop.js"));

        var response = get("/web-cache/cdn.example.com/loop.js");

        assertEquals(502, response.statusCode());
        assertEquals(WebCacheController.MAX_REDIRECTS + 1, fetched.size());
    }

    private HttpResponse<String> get(String path) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static WebCacheController.Fetched ok(String body) {
        return new WebCacheController.Fetched(200, null,
                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
    }

    private static WebCacheController.Fetched redirect(String location) {
        return new WebCacheController.Fetched(302, location, empty());
    }

    private static InputStream empty() {
        return new ByteArrayInputStream(new byte[0]);
    }
}
