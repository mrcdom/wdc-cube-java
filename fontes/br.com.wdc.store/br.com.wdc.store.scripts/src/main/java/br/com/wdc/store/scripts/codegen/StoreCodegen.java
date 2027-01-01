package br.com.wdc.store.scripts.codegen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.codegen.GenerateDesignTokens;
import br.com.wdc.framework.codegen.GenerateJooqSchema;
import br.com.wdc.framework.codegen.GenerateMessages;
import br.com.wdc.framework.codegen.GenerateOpenApi;
import br.com.wdc.framework.codegen.GenerateViewContract;
import br.com.wdc.store.api.StoreApi;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.scripts.sgbd.DBCreate;

import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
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
 * The Store's configuration of the framework's generators ({@code framework-codegen}), every path from {@code fontes/}:
 *
 * <ul>
 * <li>{@link #viewContract()}: the remote views' contract, for React, Flutter and the Java clients (TeaVM, SWT, Codename
 * One, the probe);</li>
 * <li>{@link #messages()}: the UI texts of {@code br.com.wdc.store.i18n/src/main/catalog}, for Java (and Codename One),
 * React and Flutter;</li>
 * <li>{@link #tokens()}: the design tokens of {@code br.com.wdc.store.design/src/main/tokens/tokens.json}, for Java,
 * Sass, Flutter and Vaadin's CSS;</li>
 * <li>{@link #openApi()}: {@code docs/openapi.json}, from the actions' contracts;</li>
 * <li>{@link #jooqSchema()}: the jOOQ classes of {@code persistence.impl}, from the schema {@link DBCreate} makes in an
 * H2 in memory.</li>
 * </ul>
 * <p>
 * The generated files are committed, and the guard tests of {@code br.com.wdc.store.tests} fail while one is stale.
 * Run from the {@code fontes/} directory, every generator or the ones named ({@code contract}, {@code messages},
 * {@code tokens}, {@code openapi}, {@code jooq}):
 * </p>
 *
 * <pre>
 * mvn exec:java -pl br.com.wdc.store/br.com.wdc.store.scripts \
 *     -Dexec.mainClass="br.com.wdc.store.scripts.codegen.StoreCodegen" -Dexec.args="messages"
 * </pre>
 */
public final class StoreCodegen {

    private static final String STORE = "br.com.wdc.store/";

    private static final String REMOTE = STORE + "br.com.wdc.store.view.remote/";

    private StoreCodegen() {
    }

    public static void main(String[] args) throws Exception {
        var all = args.length == 0;
        var asked = List.of(args);
        if (all || asked.contains("contract")) {
            System.out.println("View contract: " + GenerateViewContract.render(viewContract()).write());
        }
        if (all || asked.contains("messages")) {
            System.out.println("Messages: " + GenerateMessages.render(messages()).write());
        }
        if (all || asked.contains("tokens")) {
            System.out.println("Design tokens: " + GenerateDesignTokens.render(tokens()).write());
        }
        if (all || asked.contains("openapi")) {
            System.out.println("OpenAPI: " + GenerateOpenApi.render(openApi()).write());
        }
        if (asked.contains("jooq")) {
            GenerateJooqSchema.run(jooqSchema());
        }
    }

    /** {@code fontes/}, found from the working directory: the build's, or a module's under it. */
    public static Path fontes() {
        var here = Path.of("").toAbsolutePath().normalize();
        for (var dir = here; dir != null; dir = dir.getParent()) {
            if (dir.resolve("br.com.wdc.framework").toFile().isDirectory() && dir.resolve("br.com.wdc.store").toFile()
                    .isDirectory()) {
                return dir;
            }
        }
        throw new IllegalStateException("fontes/ is not above " + here);
    }

    /** The remote views' contract of the presentation's scopes. */
    public static GenerateViewContract.Config viewContract() {
        return new GenerateViewContract.Config(fontes())
                .withPresentation(StoreApplication.class.getPackageName())
                .withClassLoader(StoreApplication.class.getClassLoader())
                .withDialogMessage(Message.class)
                .withSources(
                        Path.of(STORE + "br.com.wdc.store.presentation/src/main/java"),
                        Path.of(STORE + "br.com.wdc.store.i18n/src/main/java"),
                        Path.of("br.com.wdc.framework/br.com.wdc.framework.cube/src/main/java"))
                .withTypeScript(Path.of(REMOTE + "remote.shell.react/src/scripts/generated/contract"))
                .withBridgeImport("@root/bridge")
                .withDart(Path.of(REMOTE + "remote.shell.flutter/flutter.commons/lib/src/generated/contract"))
                .withJava("br.com.wdc.store.view.remote.shell.teavm", Path.of(REMOTE + "remote.shell.teavm/src/main/java"))
                .withJava("br.com.wdc.store.view.remote.shell.swt", Path.of(REMOTE + "remote.shell.swt/src/main/java"))
                .withJava("br.com.wdc.store.view.remote.shell.cn1", Path.of(REMOTE + "remote.shell.cn1/common/src/main/java"))
                .withJava("br.com.wdc.store.view.remote.shell.probe.store",
                        Path.of(REMOTE + "remote.shell.probe/src/main/java"));
    }

    /** The UI texts. */
    public static GenerateMessages.Config messages() {
        var i18n = Path.of(STORE + "br.com.wdc.store.i18n/src/main/java/br/com/wdc/store/i18n");
        return new GenerateMessages.Config(fontes())
                .withCatalog(Path.of(STORE + "br.com.wdc.store.i18n/src/main/catalog"))
                .withCatalogLabel("br.com.wdc.store.i18n/src/main/catalog")
                .withName("the WDC Store")
                .withTextsClass("StoreMessages")
                .withFactoriesClass("Messages")
                .withJavaTexts(i18n, "br.com.wdc.store.i18n")
                .withJavaTexts(Path.of(REMOTE + "remote.shell.cn1/common/src/main/java/br/com/wdc/store/view/remote/shell/cn1/i18n"),
                        "br.com.wdc.store.view.remote.shell.cn1.i18n")
                .withJavaFactories(i18n, "br.com.wdc.store.i18n")
                .withTypeScript(Path.of(REMOTE + "remote.shell.react/src/scripts/generated/messages.ts"))
                .withDart(Path.of(REMOTE + "remote.shell.flutter/flutter.commons/lib/src/generated/messages.dart"))
                .withDartFormatImport("../utils/format_utils.dart");
    }

    /** The design tokens. */
    public static GenerateDesignTokens.Config tokens() {
        return new GenerateDesignTokens.Config(fontes())
                .withSource(Path.of(STORE + "br.com.wdc.store.design/src/main/tokens/tokens.json"))
                .withSourceLabel("br.com.wdc.store.design/src/main/tokens/tokens.json")
                .withPrefix("store")
                .withClassName("StoreTokens")
                .withTitle("The WDC Store's design tokens")
                .withJava(Path.of(STORE + "br.com.wdc.store.design/src/main/java/br/com/wdc/store/design"),
                        "br.com.wdc.store.design")
                .withJava(Path.of(REMOTE + "remote.shell.cn1/common/src/main/java/br/com/wdc/store/view/remote/shell/cn1/theme"),
                        "br.com.wdc.store.view.remote.shell.cn1.theme")
                .withScss(Path.of(REMOTE + "remote.shell.react/src/scss/generated/_tokens.scss"))
                .withScss(Path.of(STORE + "br.com.wdc.store.view.teavm/teavm.commons/src/main/scss/generated/_tokens.scss"))
                .withScss(Path.of(REMOTE + "remote.shell.cn1/common/src/main/scss/generated/_tokens.scss"))
                .withDart(Path.of(REMOTE + "remote.shell.flutter/flutter.commons/lib/src/generated/store_tokens.dart"))
                .withCss(Path.of(STORE + "br.com.wdc.store.view.vaadin/src/main/resources/META-INF/resources/styles/tokens.css"));
    }

    /** {@code docs/openapi.json}: the actions as the backend serves them, at /api. */
    public static GenerateOpenApi.Config openApi() {
        return openApi(fontes(), StoreApi.ALL, "/api")
                .withTarget(Path.of("../docs/openapi.json"));
    }

    /** The document of {@code contracts} published at {@code server}, as the backend serves it. */
    public static String openApiJson(Collection<? extends ActionContract<?, ?, ?>> contracts, String server) {
        return GenerateOpenApi.toJson(openApi(Path.of(""), contracts, server));
    }

    private static GenerateOpenApi.Config openApi(Path base, Collection<? extends ActionContract<?, ?, ?>> contracts,
            String server) {
        var root = server.endsWith("/api") ? server.substring(0, server.length() - "/api".length()) : server;
        var config = new GenerateOpenApi.Config(base)
                .withContracts(contracts)
                .withInfo(INFO)
                .withServer(server)
                .withCustomizer(document -> document.getPaths()
                        .addPathItem(IMAGE_PATH, imageRoute(root.isEmpty() ? "/" : root)));
        for (var tag : TAGS.entrySet()) {
            config.withTag(tag.getKey(), tag.getValue());
        }
        return config;
    }

    /** The jOOQ classes of {@code persistence.impl}, from the schema {@link DBCreate} makes in an H2 in memory. */
    public static GenerateJooqSchema.Config jooqSchema() {
        return new GenerateJooqSchema.Config(fontes())
                .withJdbc("jdbc:h2:mem:jooq_codegen;DB_CLOSE_DELAY=-1", "sa", "codegen")
                .withInputSchema("PUBLIC")
                // the migration log is the migrations' own, not the application's
                .withExcludes("EN_MIGRATION_LOG|SQ_MIGRATION_LOG")
                .withPrepare(connection -> new DBCreate()
                        .withConnection(connection)
                        .withSkipReset()
                        .run())
                .withTarget(Path.of(STORE + "br.com.wdc.store.persistence/persistence.impl/src/main/java"),
                        br.com.wdc.store.persistence.impl.scheme.Tables.class.getPackageName());
    }

    /** The products' image route (the backend's {@code ImageController}), which is no action. */
    public static final String IMAGE_PATH = "/image/product/{productId}.png";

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
                                .content(failure)))
                // public: no authentication
                .security(new ArrayList<>());
        return new PathItem().get(operation)
                .addServersItem(new Server().url(root));
    }

    private static final Info INFO = new Info()
            .title("WDC Store API")
            .version("1.0.0")
            .license(new License()
                    .name("MIT")
                    .url("https://opensource.org/license/mit"))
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

                    **Language and time zone.** Send `Accept-Language` and `X-Time-Zone` (an IANA zone, such as \
                    `America/Sao_Paulo`, or an offset, `-03:00`): an answer that holds a text or a day is in the \
                    first of your languages the Store speaks (`en-US`, `pt-BR`), else the first of the same base \
                    language, else `en-US`, and in your zone, else the server's. They decide only what you are \
                    shown, never what you may do.

                    **Timing.** Every answer under `/api` says how long the server took in `Server-Timing`: an \
                    action's answer as `action;dur=12.345, total;dur=13.456` (the action, then the whole answer, in \
                    milliseconds), and any other, a failure or a task's, as `total;dur=…` only.

                    **Tasks.** An action that reports how far it got (the change of a product's image) takes \
                    `Prefer: respond-async`: it is answered at once, `202`, with `Location: /api/tasks/{task}`, \
                    `Preference-Applied: respond-async` and `{"task", "progress"}`. `GET /api/tasks/{task}` answers \
                    `202` with the last report while it runs, then the action's own answer, as it would have come \
                    without the preference, kept for two minutes; `DELETE /api/tasks/{task}` says it is no longer \
                    wanted. A task is its caller's: the same user (a renewed token is the same user) with the same \
                    `X-Client-Id` as the request that started it, or it is `404`. A user holds at most four tasks, \
                    running or with an answer not read, whatever the client's id (`429` past it). Without the \
                    preference, the action answers when it is done.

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
