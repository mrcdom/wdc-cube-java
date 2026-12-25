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
 * The whole backend, whose API answers every path under {@code /api} that no action has: the remote host's own route
 * under it, where a remote page asks for its session id, is still the remote host's.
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
        StoreConfig.Internals.load(workDir.getRoot().toPath());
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
        var init = get("/api/session/init");
        assertEquals(init.body(), 200, init.statusCode());
        assertTrue(init.body(), init.body()
                .startsWith("{\"appId\":\""));

        var none = get("/api/no-such-action");
        assertEquals(none.body(), 404, none.statusCode());
        assertTrue(none.body(), none.body()
                .contains("\"api.NOT_FOUND\""));
    }

    private HttpResponse<String> get(String path) throws Exception {
        try (var http = HttpClient.newHttpClient()) {
            return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .GET()
                    .build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
