package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.EnumSet;

import org.eclipse.jetty.ee10.servlet.FilterHolder;
import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.javalin.JavalinApiRoutes;
import io.javalin.Javalin;
import io.javalin.http.HttpResponseException;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * An exception no one handled answers 500 with the API's failure body, code {@code api.INTERNAL}; a body over the
 * server's limit, 413 with the same body; and a route beside the API answers with its headers and its time.
 */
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
    public void aBodyOverTheLimit_answers413_withTheFailureBody_andTheHeadersOfTheApi() throws Exception {
        var javalin = Javalin.create(config -> {
            config.http.maxRequestSize = 1024;
            JavalinApiRoutes.beside(config, "/upload");
            config.routes.post("/upload", ctx -> ctx.result("taken"));
        }).start("127.0.0.1", 0);
        try (var http = HttpClient.newHttpClient()) {
            var response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + javalin.port()
                    + "/upload"))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(new byte[2048]))
                    .build(), HttpResponse.BodyHandlers.ofString());

            assertEquals(413, response.statusCode());
            assertTrue(response.body(), response.body()
                    .contains("\"code\":\"api.INVALID_INPUT\""));
            assertTrue(response.body(), response.body()
                    .contains("larger than the server takes"));
            assertEquals("nosniff", response.headers()
                    .firstValue("X-Content-Type-Options")
                    .orElse(null));
            assertTrue(response.headers()
                    .firstValue("Server-Timing")
                    .orElse("")
                    .startsWith("total;dur="));
        } finally {
            javalin.stop();
        }
    }

    /** What the web server refuses while the body is read, by the status it refuses it with. */
    @Test
    public void aBodyRefusedWithAnotherStatus_answersTheErrorOfThatStatus_notThatItIsTooLarge() throws Exception {
        assertRefusedBody(400, "No such encoding", "api.INVALID_INPUT", "No such encoding");
        assertRefusedBody(429, "a detail", "api.TOO_MANY_REQUESTS", Api.Error.TOO_MANY_REQUESTS.message());
        assertRefusedBody(504, "a detail", "api.UNAVAILABLE", Api.Error.UNAVAILABLE.message());
        assertRefusedBody(408, "a detail", "api.INTERNAL", Api.Error.INTERNAL.message());
    }

    private static void assertRefusedBody(int status, String detail, String code, String message) throws Exception {
        Filter refusing = (request, response, chain) -> chain.doFilter(
                new HttpServletRequestWrapper((HttpServletRequest) request) {
                    @Override
                    public ServletInputStream getInputStream() {
                        throw new HttpResponseException(status, detail);
                    }
                }, response);
        var javalin = Javalin.create(config -> {
            config.jetty.modifyServletContextHandler(handler -> handler.addFilter(new FilterHolder(refusing), "/*",
                    EnumSet.of(DispatcherType.REQUEST)));
            JavalinApiRoutes.beside(config, "/upload");
            config.routes.post("/upload", ctx -> ctx.result("taken"));
        }).start("127.0.0.1", 0);
        try (var http = HttpClient.newHttpClient()) {
            var response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + javalin.port()
                    + "/upload"))
                    .POST(HttpRequest.BodyPublishers.ofString("{}"))
                    .build(), HttpResponse.BodyHandlers.ofString());

            assertEquals(status, response.statusCode());
            assertEquals("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}", response.body());
            assertEquals("nosniff", response.headers()
                    .firstValue("X-Content-Type-Options")
                    .orElse(null));
        } finally {
            javalin.stop();
        }
    }

    @Test
    public void aRouteBesideTheApi_carriesItsHeadersAndItsTime_keepingItsOwnCache() throws Exception {
        var javalin = Javalin.create(config -> {
            JavalinApiRoutes.beside(config, "/picture/{id}.png");
            config.routes.get("/picture/{id}.png", ctx -> ctx.header("Cache-Control", "no-cache")
                    .result("png"));
        }).start("127.0.0.1", 0);
        try (var http = HttpClient.newHttpClient()) {
            var response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + javalin.port()
                    + "/picture/7.png"))
                    .build(), HttpResponse.BodyHandlers.ofString());

            assertEquals(200, response.statusCode());
            var headers = response.headers();
            assertEquals("nosniff", headers.firstValue("X-Content-Type-Options").orElse(null));
            assertEquals("DENY", headers.firstValue("X-Frame-Options").orElse(null));
            assertEquals("no-cache", headers.firstValue("Cache-Control").orElse(null));
            assertEquals(1, headers.allValues("Server-Timing").size());
            assertTrue(headers.firstValue("Server-Timing")
                    .orElse("")
                    .matches("total;dur=[0-9.]+"));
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
