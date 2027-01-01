package br.com.wdc.store.test.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.ClassRule;
import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * The limit per address on the sign-in actions ({@code /api/auth}): past it, the challenge, the login, the resume and
 * the refresh from one address get 429 with the wait, whatever they carry.
 */
public class AuthAddressLimitRestTest {

    private static final int LIMIT = 3;

    /** The environment sets the limit before its server starts. */
    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST)
            .withAuthRequestsPerMinute(LIMIT);

    private static HttpResponse<String> post(String path, String body) throws Exception {
        try (var http = HttpClient.newHttpClient()) {
            return http.send(HttpRequest.newBuilder(URI.create(env.baseUrl() + path))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    @Test
    public void pastTheLimit_everyAuthEndpointWaits() throws Exception {
        for (int i = 0; i < LIMIT; i++) {
            var answer = post("/api/auth/challenge", "{\"userName\":\"jdoe\"}");
            assertTrue("within the limit: " + answer.statusCode(), answer.statusCode() != 429);
        }
        for (var call : new String[][] { { "/api/auth/challenge", "{\"userName\":\"jdoe\"}" },
                { "/api/auth/login", "{\"userName\":\"jdoe\",\"proof\":\"AAAA\",\"nonce\":\"nonce\"}" },
                { "/api/auth/resume", "{\"token\":\"token\"}" },
                { "/api/auth/refresh", "{\"token\":\"token\"}" } }) {
            var refused = post(call[0], call[1]);
            assertEquals(call[0], 429, refused.statusCode());
            assertTrue(call[0], refused.body().contains("\"api.TOO_MANY_REQUESTS\""));
            assertTrue("the code's own text: " + refused.body(), refused.body()
                    .contains("\"" + Api.Error.TOO_MANY_REQUESTS.message() + "\""));
            var wait = Long.parseLong(refused.headers()
                    .firstValue("Retry-After")
                    .orElseThrow());
            assertTrue(call[0] + " waits: " + wait, wait > 0 && wait <= 60);
        }
    }
}
