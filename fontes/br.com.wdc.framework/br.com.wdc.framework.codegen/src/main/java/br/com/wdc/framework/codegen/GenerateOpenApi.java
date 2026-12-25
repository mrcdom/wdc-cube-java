package br.com.wdc.framework.codegen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.server.OpenApiWriter;

import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;

/**
 * Writes the OpenAPI document of an application's actions (by {@link OpenApiWriter}): the contract of its API,
 * committed, so that every change to it — an action, a field, a failure — shows in a diff and is accepted on purpose.
 * A guard test fails, with {@link GeneratedFiles#assertFresh()}, while the file does not match what the code
 * describes.
 *
 * <pre>
 * var config = new GenerateOpenApi.Config(base)
 *         .withContracts(PetShopApi.ALL)
 *         .withInfo(new Info().title("Pet Shop API").version("1.0.0"))
 *         .withTarget(Path.of("docs/openapi.json"));
 * GenerateOpenApi.render(config).write();
 * </pre>
 */
public final class GenerateOpenApi {

    /** What the document describes and where it goes, its path from {@code base}. */
    public static final class Config {

        private final Path base;
        private final List<ActionContract<?, ?, ?>> contracts = new ArrayList<>();
        private Info info = new Info().title("API")
                .version("1.0.0");
        private String server = "/api";
        private Path target;
        private final Map<String, String> tags = new LinkedHashMap<>();
        private final List<Consumer<OpenAPI>> customizers = new ArrayList<>();

        /** A configuration whose paths are taken from {@code base}. */
        public Config(Path base) {
            this.base = base.toAbsolutePath()
                    .normalize();
        }

        public Path base() {
            return base;
        }

        /** The actions' contracts. */
        public Config withContracts(Collection<? extends ActionContract<?, ?, ?>> contracts) {
            this.contracts.addAll(contracts);
            return this;
        }

        public List<ActionContract<?, ?, ?>> contracts() {
            return List.copyOf(contracts);
        }

        /** The document's title, version and description. */
        public Config withInfo(Info info) {
            this.info = info;
            return this;
        }

        public Info info() {
            return info;
        }

        /** Where the API answers: {@code /api} unless told another. */
        public Config withServer(String server) {
            this.server = server;
            return this;
        }

        public String server() {
            return server;
        }

        /** The document's file. */
        public Config withTarget(Path target) {
            this.target = target;
            return this;
        }

        public Path target() {
            return target;
        }

        /** The description of a subject's tag. */
        public Config withTag(String subject, String description) {
            this.tags.put(subject, description);
            return this;
        }

        /** A change to the document once written: a route that is no action, say. */
        public Config withCustomizer(Consumer<OpenAPI> customizer) {
            this.customizers.add(customizer);
            return this;
        }
    }

    private GenerateOpenApi() {
    }

    /** The document, by its path from the configuration's base. */
    public static GeneratedFiles render(Config config) {
        if (config.target() == null) {
            throw new IllegalStateException("The OpenAPI document needs its target");
        }
        return new GeneratedFiles("GenerateOpenApi", config.base(), Map.of(config.target(), toJson(config) + "\n"),
                List.of());
    }

    /** The document, as JSON. */
    public static String toJson(Config config) {
        var document = OpenApiWriter.document(config.contracts(), config.info(), config.server());
        for (var customizer : config.customizers) {
            customizer.accept(document);
        }
        if (document.getTags() != null) {
            for (var tag : document.getTags()) {
                var description = config.tags.get(tag.getName());
                if (description != null) {
                    tag.setDescription(description);
                }
            }
        }
        try {
            return Json.pretty(document);
        } catch (RuntimeException e) {
            throw new IllegalStateException("The OpenAPI document could not be written", e);
        }
    }
}
