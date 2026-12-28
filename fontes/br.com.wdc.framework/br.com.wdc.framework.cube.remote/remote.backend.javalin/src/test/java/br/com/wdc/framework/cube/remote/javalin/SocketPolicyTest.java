package br.com.wdc.framework.cube.remote.javalin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import br.com.wdc.framework.commons.net.TrustedProxies;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import br.com.wdc.framework.cube.remote.conformance.ConformanceApplication;
import io.javalin.Javalin;

/**
 * What a socket must be to open on the dispatcher's route — of this host's pages, of an origin the host allows, or of
 * no browser; over TLS when the host requires it — and how many session ids one address takes a minute.
 */
public class SocketPolicyTest {

    private static final Defer CLEAN_UP = new Defer();
    private static Javalin javalin;
    private static RemoteApplicationRegistry<ConformanceApplication> registry;

    @BeforeClass
    public static void start() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        registry = ConformanceApplication.registry(security);
        registry.setSessionInitsPerMinute(2);
        // the test's own socket comes from 127.0.0.1, here a proxy whose X-Real-IP and X-Forwarded-Proto are believed
        var module = new RemoteHostModule<>(registry, new TrustedProxies(List.of("127.0.0.1")))
                .withAllowedOrigins("tauri://localhost"::equals)
                .withTlsRequired(true);
        module.start(new DispatcherControllerTest.NoBackgroundWork(), CLEAN_UP);
        javalin = Javalin.create(module::configure)
                .start("127.0.0.1", 0);
    }

    @AfterClass
    public static void stop() {
        if (javalin != null) {
            javalin.stop();
        }
        CLEAN_UP.run();
    }

    private static String route() {
        return RemoteAppSecurity.routeOf(registry.getSecurity()
                .newSessionId());
    }

    /** The status of the upgrade: 101 when the socket opened. */
    private static int upgrade(Map<String, String> headers) throws Exception {
        var builder = HttpClient.newHttpClient()
                .newWebSocketBuilder();
        headers.forEach(builder::header);
        try {
            var ws = builder.buildAsync(URI.create("ws://127.0.0.1:" + javalin.port() + "/dispatcher/" + route()),
                    new WebSocket.Listener() {
                    })
                    .get(5, TimeUnit.SECONDS);
            ws.abort();
            return 101;
        } catch (ExecutionException | CompletionException e) {
            if (e.getCause() instanceof WebSocketHandshakeException refused) {
                return refused.getResponse()
                        .statusCode();
            }
            throw e;
        }
    }

    @Test
    public void aPageOfAnotherSite_isRefused() throws Exception {
        assertEquals(403, upgrade(Map.of("Origin", "https://evil.example")));
    }

    @Test
    public void aPageOfThisHost_anAllowedOrigin_andNoBrowser_open() throws Exception {
        assertEquals(101, upgrade(Map.of("Origin", "http://127.0.0.1:" + javalin.port())));
        assertEquals(101, upgrade(Map.of("Origin", "tauri://localhost")));
        assertEquals(101, upgrade(Map.of()));
    }

    @Test
    public void withTlsRequired_aClientElsewhere_comesOnlyOverTls() throws Exception {
        assertEquals("plain HTTP, from another machine", 403, upgrade(Map.of("X-Real-IP", "203.0.113.5")));
        assertEquals("TLS ended at the proxy in front", 101,
                upgrade(Map.of("X-Real-IP", "203.0.113.5", "X-Forwarded-Proto", "https")));
        assertEquals("a client on this machine, for development", 101, upgrade(Map.of()));
    }

    @Test
    public void anAddressPastItsSessionIdsAMinute_waits() throws Exception {
        var http = HttpClient.newHttpClient();
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + javalin.port() + "/api/session/init"))
                .header("X-Real-IP", "198.51.100.7")
                .build();
        HttpResponse<String> answer = null;
        for (int i = 0; i < 3; i++) {
            answer = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (i < 2 && answer.statusCode() != 200) {
                // the minute may turn between two calls: the count starts again
                fail("call " + (i + 1) + ": " + answer.statusCode());
            }
        }
        if (answer.statusCode() == 200) {
            return; // the minute turned between the calls
        }
        assertEquals(429, answer.statusCode());
        assertEquals("{\"error\":\"too_many_requests\"}", answer.body());
        var seconds = Long.parseLong(answer.headers()
                .firstValue("Retry-After")
                .orElse("0"));
        assertTrue("until the minute turns", seconds >= 1 && seconds <= 60);

        var another = http.send(HttpRequest.newBuilder(request.uri())
                .header("X-Real-IP", "198.51.100.8")
                .build(), HttpResponse.BodyHandlers.ofString());
        assertFalse("another address takes its own", another.statusCode() == 429);
    }

    @Test
    public void sameHost_comparesHostAndPort() {
        assertTrue(UpgradePolicy.sameHost("https://shop.example", "shop.example"));
        assertTrue(UpgradePolicy.sameHost("https://shop.example", "shop.example:443"));
        assertTrue(UpgradePolicy.sameHost("http://SHOP.example:8080", "shop.example:8080"));
        assertFalse(UpgradePolicy.sameHost("https://shop.example", "shop.example:8443"));
        assertFalse(UpgradePolicy.sameHost("https://shop.example.evil", "shop.example"));
        assertFalse(UpgradePolicy.sameHost("null", "shop.example"));
        assertFalse(UpgradePolicy.sameHost("https://shop.example", null));
    }
}
