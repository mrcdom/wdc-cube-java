package br.com.wdc.cube.backend;

import static org.junit.Assert.assertEquals;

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
 * The whole backend, whose last handler answers every other failure with a 500: a request larger than the web server
 * takes is still refused as too large (413), not as the server's mistake.
 */
public class RequestSizeLimitTest {

    @Rule
    public TemporaryFolder workDir = new TemporaryFolder();

    private BackendServer server;
    private int port;

    @Before
    public void setUp() throws Exception {
        var config = workDir.newFolder("config").toPath();
        Files.writeString(config.resolve("application.toml"), """
                [database]
                url = "jdbc:h2:mem:request-size-limit;DB_CLOSE_DELAY=-1"
                transaction = "non-jta"

                [security]
                jwt.secret = "request-size-limit-test-secret-of-forty-bytes"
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
    public void aRequestTooLarge_isA413() throws Exception {
        var tooLarge = "{\"userName\":\"" + "y".repeat(2 * 1024 * 1024) + "\"}";
        try (var http = HttpClient.newHttpClient()) {
            var answer = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/auth/challenge"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(tooLarge))
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(answer.body(), 413, answer.statusCode());

            // and a request that fits is answered as usual
            var fits = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/auth/challenge"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"userName\":\"jdoe\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(fits.body(), 200, fits.statusCode());
        }
    }
}
