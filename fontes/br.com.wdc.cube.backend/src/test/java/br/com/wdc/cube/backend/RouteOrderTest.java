package br.com.wdc.cube.backend;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.wdc.store.domain.StoreConfig;

/**
 * The whole backend, whose API answers every path under {@code /api} that no action has, at the root and under each
 * deployed context: the remote host's own route under it, where a remote page asks for its session id, is still the
 * remote host's, in both places. A deployed context's pages are
 * answered for any path under it that is no file, but not a path that is another route's.
 */
public class RouteOrderTest {

    @Rule
    public TemporaryFolder workDir = new TemporaryFolder();

    private BackendServer server;
    private int port;

    @Before
    public void setUp() throws Exception {
        var config = workDir.newFolder("config").toPath();
        Files.writeString(config.resolve("application.toml"), """
                [database]
                url = "jdbc:h2:mem:route-order;DB_CLOSE_DELAY=-1"
                transaction = "non-jta"

                [security]
                jwt.secret = "route-order-test-secret-of-forty-bytes-long"
                """);
        // a remote shell deployed: its context's pages, and its sessions' downloads under it
        Files.writeString(workDir.newFolder("deployment", "remote.shell.react")
                .toPath()
                .resolve("index.html"), "<html></html>");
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
    public void aRemotePage_getsItsSessionId_andAPathNoActionHas_isTheApisToRefuse() throws Exception {
        for (var prefix : new String[] { "", "/remote.shell.react" }) {
            var init = get(prefix + "/api/session/init");
            assertEquals(prefix + ": " + init.body(), 200, init.statusCode());
            assertTrue(prefix + ": " + init.body(), init.body()
                    .startsWith("{\"appId\":\""));

            var none = get(prefix + "/api/no-such-action");
            assertEquals(prefix + ": " + none.body(), 404, none.statusCode());
            assertTrue(prefix + ": " + none.body(), none.body()
                    .contains("\"api.NOT_FOUND\""));
        }
    }

    @Test
    public void aBodyOverTheServersLimit_isRefused_withTheApisFailureBody() throws Exception {
        try (var http = HttpClient.newHttpClient()) {
            var answer = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/purchases"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(new byte[(int) BackendServer.MAX_REQUEST_SIZE + 1]))
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(answer.body(), 413, answer.statusCode());
            assertTrue(answer.body(), answer.body()
                    .contains("\"code\":\"api.INVALID_INPUT\""));
        }
    }

    @Test
    public void aDownloadUnderAContext_isTheRemoteHostsToAnswer_notItsPages() throws Exception {
        var download = get("/remote.shell.react/dispatcher/no-such-route/download/1?exp=1&sig=x");
        assertEquals(404, download.statusCode());
        assertTrue(download.headers()
                .firstValue("Location")
                .isEmpty());
        assertEquals("nosniff", download.headers()
                .firstValue("X-Content-Type-Options")
                .orElse(null));

        // a path of the context's pages is still answered with them
        var page = get("/remote.shell.react/some/place");
        assertEquals(302, page.statusCode());
        assertEquals("/remote.shell.react/index.html", page.headers()
                .firstValue("Location")
                .orElse(null));
    }

    @Test
    public void aProductsImage_isAPngWithNoCharset_atTheRootAndUnderAContext() throws Exception {
        for (var path : new String[] { "/image/product/1.png", "/remote.shell.react/image/product/1.png" }) {
            var image = get(path);
            assertEquals(path, 200, image.statusCode());
            assertEquals(path, "image/png", image.headers()
                    .firstValue("Content-Type")
                    .orElse(null));
        }
    }

    private HttpResponse<String> get(String path) throws Exception {
        try (var http = HttpClient.newHttpClient()) {
            return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .GET()
                    .build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
