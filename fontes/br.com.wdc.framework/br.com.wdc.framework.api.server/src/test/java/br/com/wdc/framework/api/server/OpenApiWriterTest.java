package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.server.sample.ItemCreate;
import br.com.wdc.framework.api.server.sample.ItemDelete;
import br.com.wdc.framework.api.server.sample.ItemError;
import br.com.wdc.framework.api.server.sample.ItemImageQuery;
import br.com.wdc.framework.api.server.sample.ItemImport;
import br.com.wdc.framework.api.server.sample.ItemQuery;
import br.com.wdc.framework.api.server.sample.ItemSearch;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Schema;

/** The failures each operation of the document lists. */
public class OpenApiWriterTest {

    private static final OpenAPI DOCUMENT = OpenApiWriter.document(List.of(ItemQuery.CONTRACT, ItemCreate.CONTRACT,
            ItemDelete.CONTRACT), new Info().title("Items")
                    .version("1"), "/api");

    private static Operation operation(String route, String method) {
        var item = DOCUMENT.getPaths()
                .get(route);
        return method.equals("POST") ? item.getPost() : method.equals("DELETE") ? item.getDelete() : item.getGet();
    }

    private static String failures(Operation operation, int status) {
        var response = operation.getResponses()
                .get(Integer.toString(status));
        return response == null ? null : response.getDescription();
    }

    @Test
    public void aWriteThatKeepsItsAnswer_listsACopyStillBeingCarriedOut_afterWhatItDeclares() {
        assertEquals("`" + ItemError.DUPLICATE.code() + "`: " + ItemError.DUPLICATE.message() + "\n\n`"
                + Api.Error.IN_PROGRESS.code() + "`: " + Api.Error.IN_PROGRESS.message(),
                failures(operation("/items", "POST"), 409));
        assertEquals("`" + Api.Error.IN_PROGRESS.code() + "`: " + Api.Error.IN_PROGRESS.message(),
                failures(operation("/items/{itemId}", "DELETE"), 409));
    }

    @Test
    public void aListsOrder_isAnArrayOfTermsThatMatchTheFields_upToItsCount() {
        var document = OpenApiWriter.document(List.of(ItemSearch.CONTRACT), new Info().title("Items")
                .version("1"), "/api");
        var sort = document.getPaths()
                .get("/items")
                .getGet()
                .getParameters()
                .stream()
                .filter(p -> p.getName()
                        .equals("sort"))
                .findFirst()
                .orElseThrow();
        Schema<?> array = sort.getSchema();
        assertEquals("array", array.getType());
        assertEquals(Integer.valueOf(2), array.getMaxItems());
        assertEquals("^(NAME|ID)(:(asc|desc))?$", array.getItems()
                .getPattern());
    }

    @Test
    public void aRead_listsNoCopy() {
        assertNull(failures(operation("/items/{itemId}", "GET"), 409));
    }

    @Test
    public void whatTheActionDeclares_comesFirstWithinItsStatus() {
        var notFound = failures(operation("/items/{itemId}", "GET"), 404);
        assertEquals("`" + ItemError.NOT_FOUND.code() + "`: " + ItemError.NOT_FOUND.message(), notFound);
        var refused = failures(operation("/items", "POST"), 400);
        assertEquals("`" + Api.Error.INVALID_INPUT.code() + "`: " + Api.Error.INVALID_INPUT.message(), refused);
        assertFalse("api.NOT_FOUND only when declared", failures(operation("/items/{itemId}", "GET"), 404)
                .contains(Api.Error.NOT_FOUND.code()));
    }

    @Test
    public void anActionThatReports_offersATask_andTheTasksHaveTheirPath() {
        var document = OpenApiWriter.document(List.of(ItemQuery.CONTRACT, ItemImport.CONTRACT), new Info().title(
                "Items")
                .version("1"), "/api");
        var importing = document.getPaths()
                .get("/items/import")
                .getPost();
        assertTrue(importing.getParameters()
                .stream()
                .anyMatch(param -> param.getName().equals(Api.PREFER_HEADER) && param.getIn().equals("header")));
        assertEquals("#/components/schemas/ItemImportTask", importing.getResponses()
                .get("202")
                .getContent()
                .get("application/json")
                .getSchema()
                .get$ref());
        assertNotNull(document.getComponents()
                .getSchemas()
                .get("ItemImportTask")
                .getProperties()
                .get("progress"));
        // the headers the server sends with it
        var started = importing.getResponses()
                .get("202")
                .getHeaders();
        assertEquals(List.of("Location", "Preference-Applied", "Server-Timing"), List.copyOf(started.keySet()));
        assertEquals("one task too many", "`" + Api.Error.TOO_MANY_REQUESTS.code() + "`: "
                + Api.Error.TOO_MANY_REQUESTS.message(), failures(importing, 429));
        assertNull("an action that does not report starts no task", failures(document.getPaths()
                .get("/items/{itemId}")
                .getGet(), 429));
        var tasks = document.getPaths()
                .get(Api.TASKS_ROUTE + "/{task}");
        assertNotNull(tasks.getGet()
                .getResponses()
                .get("202")
                .getHeaders()
                .get("Server-Timing"));
        assertNotNull(tasks.getDelete()
                .getResponses()
                .get("204")
                .getHeaders()
                .get("Server-Timing"));
        assertNull("an action that does not report offers no task", document.getPaths()
                .get("/items/{itemId}")
                .getGet()
                .getResponses()
                .get("202"));
    }

    /**
     * What a standard linter asks of the document (Redocly's recommended rules): every operation says its security, an
     * empty list for one that runs without a user; {@code nullable} goes only next to a {@code type}; and the answer
     * of a running task is no {@code oneOf} of shapes that cannot be told apart.
     */
    @Test
    public void theDocument_followsTheLintersRules() {
        var document = OpenApiWriter.document(List.of(ItemQuery.CONTRACT, ItemCreate.CONTRACT, ItemImageQuery.CONTRACT,
                ItemImport.CONTRACT), new Info().title("Items")
                        .version("1"), "/api");
        document.getPaths()
                .forEach((route, item) -> item.readOperationsMap()
                        .forEach((method, operation) -> assertNotNull(method + " " + route + " says its security",
                                operation.getSecurity())));
        assertEquals("a public action needs no authentication", List.of(), document.getPaths()
                .get(ItemImageQuery.CONTRACT.route())
                .getGet()
                .getSecurity());
        assertFalse("an action of a user needs a token", document.getPaths()
                .get("/items/{itemId}")
                .getGet()
                .getSecurity()
                .isEmpty());

        var schemas = new ArrayList<Schema<?>>();
        document.getComponents()
                .getSchemas()
                .values()
                .forEach(schema -> collect(schema, schemas));
        for (var schema : schemas) {
            if (Boolean.TRUE.equals(schema.getNullable())) {
                assertNotNull("nullable next to a type: " + schema, schema.getType());
            }
        }

        var running = document.getPaths()
                .get(Api.TASKS_ROUTE + "/{task}")
                .getGet()
                .getResponses()
                .get("202")
                .getContent()
                .get("application/json")
                .getSchema();
        assertNull("no oneOf of one task", running.getOneOf());
        assertEquals("#/components/schemas/ItemImportTask", running.get$ref());
    }

    private static void collect(Schema<?> schema, List<Schema<?>> into) {
        if (schema == null) {
            return;
        }
        into.add(schema);
        if (schema.getProperties() != null) {
            schema.getProperties()
                    .values()
                    .forEach(property -> collect(property, into));
        }
        for (var parts : Arrays.asList(schema.getAllOf(), schema.getAnyOf(), schema.getOneOf())) {
            if (parts != null) {
                parts.forEach(part -> collect(part, into));
            }
        }
        collect(schema.getItems(), into);
    }

    @Test
    public void aNullableField_isANullableProperty_andAnotherIsNot() {
        var item = DOCUMENT.getComponents()
                .getSchemas()
                .get("Item");
        Schema<?> tags = (Schema<?>) item.getProperties()
                .get("tags");
        Schema<?> name = (Schema<?>) item.getProperties()
                .get("name");

        assertEquals(Boolean.TRUE, tags.getNullable());
        assertEquals("array", tags.getType());
        assertNull(name.getNullable());
    }

    @Test
    public void withoutAnActionThatReports_thereIsNoTasksPath() {
        assertNull(DOCUMENT.getPaths()
                .get(Api.TASKS_ROUTE + "/{task}"));
    }

}
