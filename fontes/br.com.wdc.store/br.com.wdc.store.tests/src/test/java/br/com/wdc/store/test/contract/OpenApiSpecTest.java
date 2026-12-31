package br.com.wdc.store.test.contract;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.BeforeClass;
import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.Api;
import br.com.wdc.store.api.StoreApi;
import br.com.wdc.store.api.impl.StoreApiImpls;
import br.com.wdc.framework.codegen.GenerateOpenApi;
import br.com.wdc.store.scripts.codegen.StoreCodegen;

/**
 * Guardrail for the OpenAPI document.
 *
 * <p>
 * The document is written from each action's contract: method, route, parameters, body, answer and errors.
 * These tests do not check the prose, which remains up to whoever edits it; they check what is verifiable: that the
 * document is valid JSON, that no reference points to a nonexistent schema, and that each action is there with its
 * route, its session and every failure it declares.
 * </p>
 *
 * <p>
 * The contract itself is committed in {@code docs/openapi.json} ({@code GenerateOpenApi}): any change to the API shows
 * there as a diff, and is accepted by generating it again.
 * </p>
 */
public class OpenApiSpecTest {

    private static final Pattern REF = Pattern.compile("\"\\$ref\"\\s*:\\s*\"#/components/schemas/([^\"]+)\"");

    private static List<ActionContract<?, ?, ?>> models;
    private static String json;
    private static JsonObject spec;

    @BeforeClass
    public static void describe() {
        models = StoreApi.ALL;
        json = StoreCodegen.openApiJson(models, "/api");
        spec = JsonParser.parseString(json).getAsJsonObject();
    }

    @Test
    public void theCommittedContractMatchesTheCode() {
        assertEquals("docs/openapi.json differs from what the code describes: the API changed. Review the change and run"
                + " StoreCodegen openapi to accept it", List.of(), GenerateOpenApi.render(StoreCodegen.openApi())
                        .problems());
    }

    @Test
    public void documentIsValidJson() {
        assertTrue("the document must declare the OpenAPI version", spec.has("openapi"));
        assertTrue(spec.has("paths"));
        assertTrue(spec.has("components"));
    }

    @Test
    public void everyReferencePointsToAnExistingSchema() {
        var schemas = spec.getAsJsonObject("components").getAsJsonObject("schemas");

        var broken = new ArrayList<String>();
        var m = REF.matcher(json);
        while (m.find()) {
            if (!schemas.has(m.group(1))) {
                broken.add(m.group(1));
            }
        }
        assertTrue("references to nonexistent schemas: " + broken, broken.isEmpty());
    }

    @Test
    public void descriptionsAreFreeOfPlaceholders() {
        assertFalse("a draft marker was left in the documentation", json.contains("TODO"));
        assertFalse(json.contains("FIXME"));
    }

    /** Each action is an operation, at its route and method, named after it. */
    @Test
    public void everyActionIsDocumented() {
        var paths = spec.getAsJsonObject("paths");
        var operations = 0;
        for (var path : paths.entrySet()) {
            var item = path.getValue().getAsJsonObject();
            if (item.has("servers")) {
                // outside the API: the products' image route, which is no action
                assertEquals("/image/product/{productId}.png", path.getKey());
                continue;
            }
            if (path.getKey().equals(Api.TASKS_ROUTE + "/{task}")) {
                // the tasks of the actions that report, which are no action
                assertTrue("there is an action that reports", models.stream()
                        .anyMatch(model -> model.progress() != null));
                assertEquals("TaskFollow", item.getAsJsonObject("get").get("operationId").getAsString());
                assertEquals("TaskStop", item.getAsJsonObject("delete").get("operationId").getAsString());
                continue;
            }
            operations += item.size();
        }
        assertEquals("one operation per action", models.size(), operations);

        for (var model : models) {
            var operation = operationOf(model);
            assertEquals(describe(model), model.actionName(),
                    operation.get("operationId").getAsString());
        }
    }

    /** An action answered without a session asks for none; every other one asks for the bearer token. */
    @Test
    public void theSessionIsDocumentedPerAction() {
        for (var model : models) {
            var operation = operationOf(model);
            var responses = operation.getAsJsonObject("responses");
            if (model.isPublic()) {
                assertTrue(describe(model) + " is public: it says it asks for no session", operation.has("security")
                        && operation.getAsJsonArray("security")
                                .isEmpty());
            } else {
                assertTrue(describe(model) + " asks for the bearer token", operation.has("security")
                        && !operation.getAsJsonArray("security")
                                .isEmpty());
                assertTrue(describe(model) + " documents the expired session",
                        responses.getAsJsonObject("401").get("description").getAsString()
                                .contains("`api.SESSION_EXPIRED`"));
            }
        }
    }

    /** Each failure an action declares is under its status, by its code. */
    @Test
    public void everyDeclaredErrorIsDocumentedUnderItsStatus() {
        for (var model : models) {
            var responses = operationOf(model).getAsJsonObject("responses");
            for (var error : model.errors()) {
                var status = String.valueOf(error.status());
                assertTrue(describe(model) + " does not document the status " + status, responses.has(status));
                var description = responses.getAsJsonObject(status).get("description").getAsString();
                assertTrue(describe(model) + " does not document " + error.code(),
                        description.contains("`" + error.code() + "`"));
            }
        }
    }

    /** The server does exactly the actions the document describes. */
    @Test
    public void theServerDoesEveryDocumentedAction() {
        assertEquals(Set.copyOf(models), Set.copyOf(StoreApiImpls.registry(token -> null)
                .contracts()));
    }

    private static String describe(ActionContract<?, ?, ?> model) {
        return model + " (" + model.actionName() + ")";
    }

    private static JsonObject operationOf(ActionContract<?, ?, ?> model) {
        var path = spec.getAsJsonObject("paths").getAsJsonObject(model.route());
        assertTrue("missing the path of " + describe(model), path != null);
        var operation = path.getAsJsonObject(model.method().name().toLowerCase(Locale.ROOT));
        assertTrue("missing the operation of " + describe(model), operation != null);
        return operation;
    }

}
