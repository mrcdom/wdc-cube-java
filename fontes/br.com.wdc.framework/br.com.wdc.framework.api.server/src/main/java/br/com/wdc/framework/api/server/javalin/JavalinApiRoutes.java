package br.com.wdc.framework.api.server.javalin;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiErrorBody;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiDispatcher;
import br.com.wdc.framework.api.server.ApiRegistry;
import br.com.wdc.framework.api.server.ApiRequest;
import br.com.wdc.framework.commons.serialization.JsonStreamWriter;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;
import io.javalin.http.HandlerType;
import io.javalin.http.HttpResponseException;
import io.javalin.http.HttpStatus;

/**
 * Publishes the actions of an {@link ApiRegistry} over HTTP, at {@code <prefix>/api}: one route of the web server per
 * action, as its contract declares it, each handed to the {@link ApiDispatcher}.
 *
 * <p>
 * Every answer under {@code <prefix>/api} carries the same headers, errors and refusals included:
 * <ul>
 * <li><b>Security:</b> {@code X-Content-Type-Options: nosniff} (the browser does not guess a type other than the one
 * declared), {@code X-Frame-Options: DENY} (no page frames the API), {@code Referrer-Policy: no-referrer}.</li>
 * <li><b>Cache:</b> {@code Cache-Control: no-store}, unless the route set its own: the answers carry user data.</li>
 * <li><b>Timing:</b> {@code Server-Timing: total;dur=<ms>}, the time the server spent on the request, which the
 * browser's developer tools show next to the network time; after the {@code action} metric the dispatcher wrote for an
 * action carried out ({@code action;dur=1.234, total;dur=1.5}).</li>
 * <li><b>Body:</b> received whole before anything answers; one over the server's limit
 * ({@code config.http.maxRequestSize}) is refused, 413, with the API's failure body ({@code api.INVALID_INPUT});
 * one the web server refuses with another status, with the error that status means.</li>
 * </ul>
 * A route that is no action, served beside them (a product's image), answers the same way through {@link #beside}.
 */
public final class JavalinApiRoutes {

    private static final String STARTED_AT = JavalinApiRoutes.class.getName() + ".startedAt";
    private static final String HEADERS_WRITTEN = JavalinApiRoutes.class.getName() + ".headersWritten";

    /** The methods a request under the API may come with that no action has: refused by the dispatcher. */
    private static final List<HandlerType> FALLBACK_METHODS = List.of(HandlerType.GET, HandlerType.POST,
            HandlerType.PUT, HandlerType.PATCH, HandlerType.DELETE);

    private JavalinApiRoutes() {
        // prevent instantiation
    }

    /**
     * Publishes the actions at {@code <prefix>/api}. A path under it that no action has is answered here, with the API's
     * failure body, and the web server takes the first route that matches: another route under {@code <prefix>/api}
     * is registered before this one.
     *
     * @param prefix     {@code ""} or a frontend context ({@code /react})
     * @param registry   a registry that has started ({@link ApiRegistry#requireExactly})
     * @param dispatcher its dispatcher
     */
    public static void configure(JavalinConfig config, String prefix, ApiRegistry registry, ApiDispatcher dispatcher) {
        var base = prefix + "/api";

        // the whole body first (413 past the limit), then the headers and the time, on every answer under the base
        beside(config, base + "/*");

        // the web server takes the first route that matches: a fixed segment goes before a variable one
        // (/products/prices before /products/{productId})
        var contracts = registry.contracts()
                .stream()
                .sorted(Comparator.comparingInt(contract -> contract.routeVariables().size()))
                .toList();
        for (var contract : contracts) {
            var type = HandlerType.findOrCreate(contract.method().name());
            config.routes.addHttpHandler(type, base + contract.route(), ctx -> answer(ctx, base, dispatcher));
        }
        // after the actions' routes: a path or a method no action has is the dispatcher's to refuse, with the API's
        // failure body (404, or 405 with the methods the path has in Allow)
        for (var type : FALLBACK_METHODS) {
            config.routes.addHttpHandler(type, base + "/*", ctx -> answer(ctx, base, dispatcher));
        }
    }

    /**
     * Answers the requests to {@code path} (in Javalin's form: {@code /image/product/{productId}.png}, or a wildcard) as
     * the API answers its own: the whole body received first (413 past the server's limit), the security headers, and
     * {@code Server-Timing: total}. For a route that is no action, served beside them (a product's image).
     */
    public static void beside(JavalinConfig config, String path) {
        config.routes.before(path, JavalinApiRoutes::receive);
        config.routes.after(path, JavalinApiRoutes::writeHeaders);
    }

    /**
     * Answers {@code failure} with the API's failure body ({@link ApiErrorBody}): what a failure outside any action,
     * such as an exception no one handled, answers.
     */
    public static void answerFailure(Context ctx, ApiException failure) {
        answerFailure(ctx, failure, failure.error()
                .status());
    }

    /** Answers {@code failure} with the API's failure body, and {@code status} in place of its error's. */
    public static void answerFailure(Context ctx, ApiException failure, int status) {
        var out = new JsonStreamWriter();
        ApiErrorBody.CODEC.write(out, ApiErrorBody.of(failure));
        ctx.status(status);
        ctx.header("Cache-Control", "no-store");
        ctx.result(out.result()
                .getBytes(StandardCharsets.UTF_8));
        ctx.contentType("application/json");
    }

    private static void answer(Context ctx, String base, ApiDispatcher dispatcher) {
        var response = dispatcher.dispatch(new ApiRequest(ctx.method().name(), ctx.path().substring(base.length()),
                ctx.queryParamMap(), ctx::header, ctx.bodyAsBytes(), ctx.ip()));
        ctx.status(response.status());
        // a Location the dispatcher gives is under the API's base (a task's, /tasks/<id>): here it gets the base
        response.headers()
                .forEach((name, value) -> ctx.header(name,
                        "Location".equalsIgnoreCase(name) && value.startsWith("/") ? base + value : value));
        ctx.result(response.body());
        if (response.contentType() != null) {
            ctx.contentType(response.contentType());
            if (!response.contentType().startsWith("application/json")) {
                // bytes are bytes: no charset
                ctx.res().setCharacterEncoding((String) null);
            }
        }
    }

    /**
     * Receives the whole body before anything answers. A route that answers first (a refusal of the path or of the
     * token) would leave the rest of the body on its way: the server then closes the connection with data unread, which
     * resets it, and the client may lose the very answer it was sent. Read here, the body is kept for the route; one
     * the web server refuses (over the limit, 413) is answered with the API's failure body, and the request goes no
     * further.
     */
    private static void receive(Context ctx) {
        ctx.attribute(STARTED_AT, System.nanoTime());
        try {
            ctx.bodyAsBytes();
        } catch (HttpResponseException refused) {
            answerFailure(ctx, failureOf(refused), refused.getStatus());
            writeHeaders(ctx);
            ctx.skipRemainingHandlers();
        }
    }

    /**
     * The API's failure for a body the web server refused: a 413 says it is too large; another status is the error it
     * means, and only {@link Api.Error#INVALID_INPUT} keeps the web server's detail, as everywhere in the API.
     */
    private static ApiException failureOf(HttpResponseException refused) {
        if (refused.getStatus() == HttpStatus.CONTENT_TOO_LARGE.getCode()) {
            return new ApiException(Api.Error.INVALID_INPUT, "The request's body is larger than the server takes",
                    Map.of());
        }
        var error = Api.Error.ofStatus(refused.getStatus());
        var detail = refused.getMessage();
        return error == Api.Error.INVALID_INPUT && detail != null && !detail.isBlank()
                ? new ApiException(error, detail, Map.of())
                : new ApiException(error);
    }

    /** The security headers, and the total time after the action's own, once per request. */
    private static void writeHeaders(Context ctx) {
        if (Boolean.TRUE.equals(ctx.attribute(HEADERS_WRITTEN))) {
            return;
        }
        ctx.attribute(HEADERS_WRITTEN, true);
        securityHeaders(ctx);
        var res = ctx.res();
        Long startedAt = ctx.attribute(STARTED_AT);
        if (startedAt != null) {
            var millis = (System.nanoTime() - startedAt) / 1_000_000.0;
            var total = String.format(Locale.ROOT, "total;dur=%.3f", millis);
            var action = res.getHeader("Server-Timing");
            res.setHeader("Server-Timing", action == null ? total : action + ", " + total);
        }
    }

    /**
     * Serves {@code json}, the API's OpenAPI document, at {@code path}, with the headers of the API's answers.
     */
    public static void document(JavalinConfig config, String path, String json) {
        config.routes.get(path, ctx -> {
            securityHeaders(ctx);
            ctx.contentType("application/json")
                    .result(json);
        });
    }

    /**
     * The headers every answer of the API carries, and a document served beside it (its OpenAPI): no sniffing of the
     * content type, no framing, no referrer, and no store unless the answer said how it may be kept.
     */
    public static void securityHeaders(Context ctx) {
        var res = ctx.res();
        res.setHeader("X-Content-Type-Options", "nosniff");
        res.setHeader("X-Frame-Options", "DENY");
        res.setHeader("Referrer-Policy", "no-referrer");
        if (res.getHeader("Cache-Control") == null) {
            res.setHeader("Cache-Control", "no-store");
        }
    }

}
