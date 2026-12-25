package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.javalin.JavalinApiRoutes;
import io.javalin.Javalin;

/** An exception no one handled answers 500 with the API's failure body, code {@code api.INTERNAL}. */
public class FailureBodyRestTest {

    @Test
    public void anExceptionNoOneHandled_answersInternal_withTheFailureBody() throws Exception {
        var javalin = Javalin.create(config -> {
            config.routes.exception(Exception.class,
                    (e, ctx) -> JavalinApiRoutes.answerFailure(ctx, new ApiException(Api.Error.INTERNAL)));
            config.routes.get("/broken", ctx -> {
                throw new IllegalStateException("a bug");
            });
        }).start("127.0.0.1", 0);
        try (var http = HttpClient.newHttpClient()) {
            var response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + javalin.port()
                    + "/broken"))
                    .build(), HttpResponse.BodyHandlers.ofString());

            assertEquals(500, response.statusCode());
            assertEquals("application/json", response.headers()
                    .firstValue("Content-Type")
                    .orElse(""));
            assertTrue(response.body(), response.body()
                    .contains("\"code\":\"api.INTERNAL\""));
            assertTrue("the bug's text stays in the server", !response.body()
                    .contains("a bug"));
        } finally {
            javalin.stop();
        }
    }

    @Test
    public void theOpenApiDocument_carriesTheHeadersOfTheApi() throws Exception {
        var javalin = Javalin.create(config -> JavalinApiRoutes.document(config, "/openapi.json", "{}"))
                .start("127.0.0.1", 0);
        try (var http = HttpClient.newHttpClient()) {
            var response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + javalin.port()
                    + "/openapi.json"))
                    .build(), HttpResponse.BodyHandlers.ofString());

            assertEquals(200, response.statusCode());
            assertEquals("{}", response.body());
            var headers = response.headers();
            assertEquals("nosniff", headers.firstValue("X-Content-Type-Options").orElse(null));
            assertEquals("DENY", headers.firstValue("X-Frame-Options").orElse(null));
            assertEquals("no-referrer", headers.firstValue("Referrer-Policy").orElse(null));
            assertEquals("no-store", headers.firstValue("Cache-Control").orElse(null));
        } finally {
            javalin.stop();
        }
    }
}
