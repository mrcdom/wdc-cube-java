package br.com.wdc.store.test.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.ClassRule;
import org.junit.Test;

import br.com.wdc.framework.domain.repository.RowCap;
import br.com.wdc.store.api.StoreApi;
import br.com.wdc.store.test.util.RestSession;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * A parameter out of the bounds its contract declares is refused when the request is read, with
 * {@code api.INVALID_INPUT}, rather than brought into them: the products' {@code limit} and the purchases'
 * {@code page} and {@code pageSize}.
 */
public class ParameterBoundsRestTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST);

    @Test
    public void theCapTheContractsSay_isTheServers() {
        assertEquals(RowCap.MAX_ROWS, StoreApi.MAX_ROWS);
    }

    @Test
    public void aLimitOutOfItsBounds_isRefused() throws Exception {
        env.resetDatabase();
        var token = RestSession.signIn("jdoe")
                .session()
                .accessToken();

        assertRefused(get("/products?limit=0", token), "limit is at least 1");
        assertRefused(get("/products?limit=" + (StoreApi.MAX_ROWS + 1), token), "limit is at most " + StoreApi.MAX_ROWS);
        assertEquals(200, get("/products?limit=" + StoreApi.MAX_ROWS, token).statusCode());

        assertRefused(get("/purchases?page=0", token), "page is at least 1");
        assertRefused(get("/purchases?pageSize=0", token), "pageSize is at least 1");
        assertRefused(get("/purchases?pageSize=" + (StoreApi.MAX_ROWS + 1), token), "pageSize is at most");
        assertEquals(200, get("/purchases?page=1&pageSize=" + StoreApi.MAX_ROWS, token).statusCode());
    }

    private static void assertRefused(HttpResponse<String> response, String detail) {
        assertEquals(response.body(), 400, response.statusCode());
        assertTrue(response.body(), response.body()
                .contains("api.INVALID_INPUT"));
        assertTrue(response.body(), response.body()
                .contains(detail));
    }

    private static HttpResponse<String> get(String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(env.baseUrl() + "/api" + path))
                .header("Authorization", "Bearer " + token)
                .build();
        try (var http = HttpClient.newHttpClient()) {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}
