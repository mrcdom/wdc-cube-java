package br.com.wdc.store.test.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.RestSession;
import br.com.wdc.store.test.util.TestEnvironment;

/** The security, cache and timing headers on every API response, errors included. */
public class ApiResponseHeadersTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    private HttpResponse<String> get(String path, String... headers) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(env.baseUrl() + path))
                .GET();
        for (var i = 0; i < headers.length; i += 2) {
            request.header(headers[i], headers[i + 1]);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void assertHeaders(HttpResponse<String> response) {
        var headers = response.headers();
        assertEquals("nosniff", headers.firstValue("X-Content-Type-Options").orElse(null));
        assertEquals("DENY", headers.firstValue("X-Frame-Options").orElse(null));
        assertEquals("no-referrer", headers.firstValue("Referrer-Policy").orElse(null));
        assertEquals("no-store", headers.firstValue("Cache-Control").orElse(null));
        assertTrue(headers.firstValue("Server-Timing")
                .orElse("")
                .matches("(action;dur=\\d+\\.\\d{3}, )?total;dur=\\d+\\.\\d{3}"));
    }

    @Test
    public void aSuccessfulAnswer_carriesTheHeaders() throws Exception {
        var token = RestSession.signIn("jdoe")
                .api()
                .accessToken();
        var response = get("/api/products/" + DBReset.COFFEE_MAKER_ID, "Authorization", "Bearer " + token);

        assertEquals(200, response.statusCode());
        assertHeaders(response);
        assertTrue("an action carried out tells its own time", response.headers()
                .firstValue("Server-Timing")
                .orElse("")
                .startsWith("action;dur="));
    }

    @Test
    public void aRefusal_carriesTheHeadersToo() throws Exception {
        var response = get("/api/products");

        assertEquals(401, response.statusCode());
        assertHeaders(response);
    }
}
