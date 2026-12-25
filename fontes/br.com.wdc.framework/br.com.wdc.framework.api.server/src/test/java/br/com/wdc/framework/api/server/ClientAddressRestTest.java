package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertEquals;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.api.server.javalin.ClientAddress;
import br.com.wdc.framework.commons.net.TrustedProxies;
import io.javalin.Javalin;

/**
 * {@code ctx.ip()} on every route is the client's address: the one {@code X-Real-IP} names when the request comes
 * from a trusted proxy, the connection's own from anyone else.
 */
public class ClientAddressRestTest {

    private static String ipSeenBy(TrustedProxies proxies, String realIp) throws Exception {
        var javalin = Javalin.create(config -> {
            ClientAddress.install(config, proxies);
            config.routes.get("/ip", ctx -> ctx.result(ctx.ip()));
        }).start("127.0.0.1", 0);
        try (var http = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + javalin.port() + "/ip"));
            if (realIp != null) {
                request.header("X-Real-IP", realIp);
            }
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString())
                    .body();
        } finally {
            javalin.stop();
        }
    }

    @Test
    public void withNoProxy_theHeaderIsNotBelieved() throws Exception {
        assertEquals("127.0.0.1", ipSeenBy(TrustedProxies.NONE, "198.51.100.7"));
    }

    @Test
    public void fromATrustedProxy_theHeaderNamesTheClient() throws Exception {
        var proxies = new TrustedProxies(List.of("127.0.0.0/8"));

        assertEquals("198.51.100.7", ipSeenBy(proxies, "198.51.100.7"));
        assertEquals("a header that is no address", "127.0.0.1", ipSeenBy(proxies, "example.com"));
    }

    @Test
    public void fromAnyoneElse_theHeaderIsNotBelieved() throws Exception {
        assertEquals("127.0.0.1", ipSeenBy(new TrustedProxies(List.of("10.0.0.5")), "198.51.100.7"));
    }
}
