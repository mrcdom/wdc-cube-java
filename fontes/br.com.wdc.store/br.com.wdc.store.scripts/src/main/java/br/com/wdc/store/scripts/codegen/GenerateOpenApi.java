package br.com.wdc.store.scripts.codegen;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;

import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.server.OpenApiWriter;
import br.com.wdc.store.api.StoreApi;

import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.servers.Server;

/**
 * Writes the OpenAPI document of the store's actions ({@link StoreApi#ALL}, by {@link OpenApiWriter}) to
 * {@code docs/openapi.json}: the contract of the API, committed, so that every change to it — an action, a field, a
 * failure — shows in a diff and is accepted on purpose. {@code OpenApiSpecTest} fails while the file does not match
 * what the code describes.
 *
 * <pre>
 * mvn exec:java -pl br.com.wdc.store/br.com.wdc.store.scripts \
 *     -Dexec.mainClass="br.com.wdc.store.scripts.codegen.GenerateOpenApi"
 * </pre>
 */
public final class GenerateOpenApi {

    /** The document, from {@code fontes/}. */
    public static final Path TARGET = Path.of("../docs/openapi.json");

    private GenerateOpenApi() {
    }

    public static void main(String[] args) {
        var fontes = Path.of(args.length > 0 ? args[0] : ".").toAbsolutePath().normalize();
        for (var file : render(fontes).entrySet()) {
            GenerateMessages.write(fontes.resolve(file.getKey()).normalize(), file.getValue());
        }
    }

    /** The document (path relative to {@code fontes/} → content), for the backend, which serves the API at /api. */
    public static Map<Path, String> render(Path fontes) {
        return Map.of(TARGET, toJson(StoreApi.ALL, "/api") + "\n");
    }

    /**
     * The document of the actions, published at {@code server} ({@code /api}), with the products' image route, which is
     * no action and answers next to the API ({@code server} without its {@code /api}).
     */
    public static String toJson(Collection<? extends ActionContract<?, ?, ?>> contracts, String server) {
        var document = OpenApiWriter.document(contracts, INFO, server);
        var root = server.endsWith("/api") ? server.substring(0, server.length() - "/api".length()) : server;
        document.getPaths()
                .addPathItem(IMAGE_PATH, imageRoute(root.isEmpty() ? "/" : root));
        for (var tag : document.getTags()) {
            tag.setDescription(TAGS.get(tag.getName()));
        }
        try {
            return Json.pretty(document);
        } catch (RuntimeException e) {
            throw new IllegalStateException("The OpenAPI document could not be written", e);
        }
    }

    /** The products' image route (the backend's {@code ImageController}). */
    static final String IMAGE_PATH = "/image/product/{productId}.png";

    private static PathItem imageRoute(String root) {
        var failure = new Content().addMediaType("application/json", new MediaType()
                .schema(new Schema<>().$ref("#/components/schemas/ApiErrorBody")));
        var operation = new Operation()
                .addTagsItem("product")
                .operationId("productImage")
                .summary("A product's image")
                .description("The image as PNG, scaled to `size` pixels on its longer side when asked (16 to 1024; a "
                        + "number outside is brought into it). Revalidated by `ETag`: `If-None-Match` with the current "
                        + "one answers 304. Public: an `<img>` points at it.")
                .addParametersItem(new Parameter().in("path")
                        .name("productId")
                        .required(true)
                        .description("The product")
                        .schema(new IntegerSchema().format("int64")))
                .addParametersItem(new Parameter().in("query")
                        .name("size")
                        .description("Pixels on the longer side, 16 to 1024; the original without it")
                        .schema(new IntegerSchema().format("int32")))
                .addParametersItem(new Parameter().in("header")
                        .name("If-None-Match")
                        .description("The `ETag` of the image already held")
                        .schema(new StringSchema()))
                .responses(new ApiResponses()
                        .addApiResponse("200", new ApiResponse().description("The image")
                                .content(new Content().addMediaType("image/png", new MediaType()
                                        .schema(new StringSchema().format("binary")))))
                        .addApiResponse("204", new ApiResponse().description("The product has no image"))
                        .addApiResponse("304", new ApiResponse().description("The image held is the current one"))
                        .addApiResponse("400", new ApiResponse()
                                .description("`api.INVALID_INPUT`: the address names no product number, or `size` is "
                                        + "no number")
                                .content(failure))
                        .addApiResponse("404", new ApiResponse().description("`api.NOT_FOUND`: no such product")
                                .content(failure))
                        .addApiResponse("500", new ApiResponse().description("`api.INTERNAL`: anything else went wrong")
                                .content(failure))
                        .addApiResponse("503", new ApiResponse().description("`api.UNAVAILABLE`: the database is out of "
                                + "reach")
                                .content(failure)));
        return new PathItem().get(operation)
                .addServersItem(new Server().url(root));
    }

    private static final Info INFO = new Info()
            .title("WDC Store API")
            .version("1.0.0")
            .description("""
                    The WDC Store's actions: each a use case, at a route of its own under `/api` \
                    (`GET /api/products/{productId}`, `POST /api/purchases`, …), for the user the token names. Every \
                    client of the Store calls them — the apps over HTTP, the presentations inside the server — and \
                    nothing else reaches the data.

                    **Errors.** Every failure answers its status with `{"code", "message", "params"}` \
                    (`ApiErrorBody`); `code` is `subject.NAME` (`purchase.INVALID_ITEM`), or one of the common ones \
                    (`api.INVALID_INPUT`, `api.SESSION_EXPIRED`, `api.FORBIDDEN`, `api.IN_PROGRESS`, \
                    `api.TOO_MANY_REQUESTS`, `api.UNAVAILABLE`, `api.INTERNAL`, …), a path with no action included \
                    (`api.NOT_FOUND`, `api.METHOD_NOT_ALLOWED`). Each operation lists exactly the ones it may answer.

                    **Writes.** Send `X-Request-Id` on each write, a new id per call (the same when you send the call \
                    again), and `X-Client-Id`, the same for every call of one client, at most 64 characters: a write, \
                    public or not, is carried out once per caller, id, method and address (and, without a token, \
                    body), so a call your HTTP client sends again gets the first one's answer and is not made twice; \
                    one that arrives while the first still runs is 409 `api.IN_PROGRESS`. Make both ids at random: a \
                    counter is someone else's id too. The sign-in, the resume and the renewal keep no answer, since \
                    theirs are tokens: a copy runs again.

                    **Security.** The server always runs with a JWT secret: every action requires \
                    `Authorization: Bearer <accessToken>`, except the session's, which give the token \
                    (`POST /api/auth/challenge`, then `POST /api/auth/login`; `POST /api/auth/refresh` renews it), \
                    and the product image. An action for some roles only says which in its summary, and refuses \
                    anyone else with 403 `api.FORBIDDEN`. The tokens are signed with `security.jwt.secret`, or, \
                    without it, with a key the server makes once and keeps in its work directory: security is \
                    always on.
                    """);

    /** What each subject is, for its tag. */
    private static final Map<String, String> TAGS = Map.of(
            "product", "The catalog, as the presentation reads it, the products' images, and the change of a price, "
                    + "which only the roles ADMIN and MANAGER may make.",
            "purchase", "The caller's purchases: the statement, a receipt, a checkout.",
            "session", "Signing in (SCRAM-SHA-256 challenge and proof), resuming, renewing and ending a session; who "
                    + "it is for.");
}
