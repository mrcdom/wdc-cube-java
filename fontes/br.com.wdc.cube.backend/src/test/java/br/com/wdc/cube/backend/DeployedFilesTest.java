package br.com.wdc.cube.backend;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.wdc.store.domain.StoreConfig;

/**
 * The whole backend, serving a deployed context's files from {@code deployment/<context>}: its page at the context's
 * path, a {@code .wasm} and a {@code .mjs} with their own types and no charset, and any other file whatever its extension.
 */
public class DeployedFilesTest {

    private static final String PAGE = "<!doctype html><title>teavm</title>";
    private static final byte[] WASM = { 0, 0x61, 0x73, 0x6d, 1, 0, 0, 0 };

    @Rule
    public TemporaryFolder workDir = new TemporaryFolder();

    private BackendServer server;
    private int port;
    private Path context;

    @Before
    public void setUp() throws Exception {
        var config = workDir.newFolder("config").toPath();
        Files.writeString(config.resolve("application.toml"), """
                [database]
                url = "jdbc:h2:mem:deployed-files;DB_CLOSE_DELAY=-1"
                transaction = "non-jta"

                [security]
                jwt.secret = "deployed-files-test-secret-of-forty-bytes"
                """);
        context = workDir.newFolder("deployment", "teavm.web").toPath();
        Files.writeString(context.resolve("index.html"), PAGE);
        Files.write(context.resolve("app.wasm"), WASM);
        Files.writeString(context.resolve("app.mjs"), "export {}");
        // the real path: the static files refuse one reached through a link (the temporary folder, on macOS)
        StoreConfig.Internals.load(workDir.getRoot()
                .toPath()
                .toRealPath());
        try (var socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        server = new BackendServer(port, false);
        server.start();
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    public void theContextsPage_isAnsweredAtItsPathAndItsIndex_andWithTheSlashIsRedirectedToItsIndex()
            throws Exception {
        for (var path : new String[] { "/teavm.web", "/teavm.web/index.html" }) {
            var page = get(path);
            assertEquals(path, 200, page.statusCode());
            assertEquals(path, PAGE, new String(page.body(), StandardCharsets.UTF_8));
        }
        // the pages' fallback, before the static files, sends the path with the slash to the page
        var slash = get("/teavm.web/");
        assertEquals(302, slash.statusCode());
        assertEquals("/teavm.web/index.html", header(slash, "Location"));
    }

    @Test
    public void aModule_hasItsOwnType_withNoCharset() throws Exception {
        var wasm = get("/teavm.web/app.wasm");
        assertEquals(200, wasm.statusCode());
        assertEquals("application/wasm", header(wasm, "Content-Type"));
        assertArrayEquals(WASM, wasm.body());

        var script = get("/teavm.web/app.mjs");
        assertEquals(200, script.statusCode());
        assertEquals("application/javascript", header(script, "Content-Type"));
    }

    @Test
    public void aDeployedFile_isServedWhateverItsExtension_andAPathThatIsNoFileGoesToThePage() throws Exception {
        for (var name : List.of("app.js.LICENSE.txt", "favicon.ico", "photo.webp", "photo.jpeg", "app.webmanifest",
                "AssetManifest.bin", "no-extension", "img/a b.avif", "a+b.txt", "100%.txt")) {
            var file = context.resolve(name);
            Files.createDirectories(file.getParent());
            Files.writeString(file, "content of " + name);
            var answer = get("/teavm.web/" + name.replace("%", "%25")
                    .replace(" ", "%20"));
            assertEquals(name, 200, answer.statusCode());
            assertEquals("content of " + name, new String(answer.body(), StandardCharsets.UTF_8));
        }
        // no file there: an address of the client's, or a folder; nor is a path whose slash, percent sign or dots are
        // encoded, or that has an empty segment, a file's
        for (var path : List.of("/teavm.web/none.txt", "/teavm.web/some/place", "/teavm.web/img",
                "/teavm.web/bad%5C..%5Cname", "/teavm.web/some%2Fplace", "/teavm.web/img%2Fa%20b.avif",
                "/teavm.web/a%25b", "/teavm.web/a//b", "/teavm.web/%252e%252e/x",
                "/teavm.web/..%2f..%2fconfig%2fapplication.toml")) {
            assertGoesToThePage(path);
        }
        assertEquals("outside a context there is no page", 404, get("/a%2Fb").statusCode());
        assertEquals("a missing file of a page's own kind says so", 404, get("/teavm.web/none.js").statusCode());
    }

    @Test
    public void aDeployedFile_hasItsOwnType_andNoneTheServerKnowsIsBytes() throws Exception {
        for (var file : Map.of("app.webmanifest", "application/manifest+json", "notices.txt", "text/plain", "LICENSE",
                "application/octet-stream", "data.unknown", "application/octet-stream")
                .entrySet()) {
            Files.writeString(context.resolve(file.getKey()), "content");
            var answer = get("/teavm.web/" + file.getKey());
            assertEquals(file.getKey(), 200, answer.statusCode());
            assertEquals(file.getKey(), file.getValue(), header(answer, "Content-Type").split(";")[0]);
        }
    }

    @Test
    public void aHiddenFile_leftInTheFolder_isNotServed_whateverItsExtension() throws Exception {
        var hidden = List.of(".env", ".keys.json", ".git/config", ".git/settings.json", ".git/api/data.json",
                ".git/dispatcher/data.json", "api/.keys.json", "dispatcher/.keys.json");
        for (var name : hidden) {
            var file = context.resolve(name);
            Files.createDirectories(file.getParent());
            Files.writeString(file, "secret");
            assertGoesToThePage("/teavm.web/" + name);
        }
        for (var name : List.of("%2Eenv", "%2Ekeys.json", "%2Egit/settings.json", "%2Egit/api/data.json")) {
            assertGoesToThePage("/teavm.web/" + name);
        }
        // another way to write the context's own name opens no other way to them
        for (var written : List.of("/%74eavm.web/", "//teavm.web/", "/teavm.web//", "/teavm.web;a=b/", "/;a/teavm.web/",
                "/x/../teavm.web/", "/./teavm.web/")) {
            for (var name : hidden) {
                assertNotEquals(written + name, 200, get(written + name).statusCode());
            }
        }
    }

    private void assertGoesToThePage(String path) throws Exception {
        var answer = get(path);
        assertEquals(path, 302, answer.statusCode());
        assertEquals(path, "/teavm.web/index.html", header(answer, "Location"));
    }

    private HttpResponse<byte[]> get(String path) throws Exception {
        try (var http = HttpClient.newHttpClient()) {
            return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .build(), HttpResponse.BodyHandlers.ofByteArray());
        }
    }

    private static String header(HttpResponse<?> response, String name) {
        return response.headers()
                .firstValue(name)
                .orElse(null);
    }
}
