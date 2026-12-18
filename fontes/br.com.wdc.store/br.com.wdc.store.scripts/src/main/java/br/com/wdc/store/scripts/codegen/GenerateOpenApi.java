package br.com.wdc.store.scripts.codegen;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import br.com.wdc.framework.api.server.ActionModel;
import br.com.wdc.framework.api.server.OpenApiWriter;
import br.com.wdc.store.api.impl.StoreApiImpls;

import io.swagger.v3.oas.models.info.Info;

/**
 * Writes the OpenAPI document of the store's actions ({@link StoreApiImpls}, by {@link OpenApiWriter}) to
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
        return Map.of(TARGET, toJson(StoreApiImpls.registry(token -> null)
                .start(), "/api") + "\n");
    }

    /** The document of the actions, published at {@code server} ({@code /api}). */
    public static String toJson(List<ActionModel> models, String server) {
        return OpenApiWriter.toJson(models, INFO, server);
    }

    private static final Info INFO = new Info()
            .title("WDC Store API")
            .version("1.0.0")
            .description("""
                    The actions of the WDC Store: each one a route, with what it takes and what it gives back. The \
                    presenters call the same actions, in the server's process or over this API.

                    **Session**: sign in with `POST /auth/challenge` and then `POST /auth/login` (SCRAM-SHA-256: the \
                    password never leaves the client), and send the access token as `Authorization: Bearer`. When \
                    the server refuses it as expired (`401`, `api.SESSION_EXPIRED`), renew it with `POST /auth/refresh`.

                    **Failures**: every failure answers its status and an `ApiErrorBody`, whose `code` (`subject.NAME`) \
                    says what failed.

                    **Writes**: a write that carries `X-Request-Id` is carried out once per id, however many times it \
                    arrives.
                    """);
}
