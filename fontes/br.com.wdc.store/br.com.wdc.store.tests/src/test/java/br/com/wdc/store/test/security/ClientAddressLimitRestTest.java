package br.com.wdc.store.test.security;

import static org.junit.Assert.assertEquals;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * Behind a trusted proxy, the sign-in's limit per address counts each client the proxy tells ({@code X-Real-IP}), not
 * the proxy: one client past its limit leaves the others alone.
 */
public class ClientAddressLimitRestTest {

    private static final int LIMIT = 2;

    /** The test's own connections come from 127.0.0.1, listed as the proxy in front. */
    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST)
            .withAuthRequestsPerMinute(LIMIT)
            .withTrustedProxies("127.0.0.1");

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    private static int challengeFrom(String client) throws Exception {
        try (var http = HttpClient.newHttpClient()) {
            return http.send(HttpRequest.newBuilder(URI.create(env.baseUrl() + "/api/auth/challenge"))
                    .header("Content-Type", "application/json")
                    .header("X-Real-IP", client)
                    .POST(HttpRequest.BodyPublishers.ofString("{\"userName\":\"jdoe\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString())
                    .statusCode();
        }
    }

    @Test
    public void eachClientTheProxyTells_hasItsOwnCount() throws Exception {
        for (int i = 0; i < LIMIT; i++) {
            assertEquals(200, challengeFrom("198.51.100.7"));
        }
        assertEquals("past its limit", 429, challengeFrom("198.51.100.7"));
        assertEquals("another client behind the same proxy", 200, challengeFrom("203.0.113.9"));
    }
}
