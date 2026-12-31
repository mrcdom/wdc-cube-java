package br.com.wdc.store.test.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.ClassRule;
import org.junit.Test;

import br.com.wdc.store.test.util.TestEnvironment;

/**
 * A path or a method no action has, under the API, is refused with the API's failure body: 404, or 405 with the
 * methods the path has in {@code Allow}.
 */
public class ApiUnknownRouteRestTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST);

    private static HttpResponse<String> send(String method, String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(env.baseUrl() + path))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        return HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    public void aPathNoActionHas_isNotFound_withTheFailureBody() throws Exception {
        var response = send("GET", "/api/nothing");

        assertEquals(404, response.statusCode());
        assertEquals("application/json", response.headers()
                .firstValue("Content-Type")
                .orElse(""));
        assertTrue(response.body(), response.body()
                .contains("\"code\":\"api.NOT_FOUND\""));
    }

    @Test
    public void aMethodThePathHasNot_isNotAllowed_withTheFailureBody_andAllow() throws Exception {
        var response = send("DELETE", "/api/products");

        assertEquals(405, response.statusCode());
        assertEquals("GET", response.headers()
                .firstValue("Allow")
                .orElse(""));
        assertTrue(response.body(), response.body()
                .contains("\"code\":\"api.METHOD_NOT_ALLOWED\""));
    }
}
