package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.server.sample.ItemCreate;
import br.com.wdc.framework.api.server.sample.ItemDelete;
import br.com.wdc.framework.api.server.sample.ItemError;
import br.com.wdc.framework.api.server.sample.ItemImport;
import br.com.wdc.framework.api.server.sample.ItemQuery;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;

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
        var tasks = document.getPaths()
                .get(Api.TASKS_ROUTE + "/{task}");
        assertNotNull(tasks.getGet());
        assertNotNull(tasks.getDelete());
        assertNull("an action that does not report offers no task", document.getPaths()
                .get("/items/{itemId}")
                .getGet()
                .getResponses()
                .get("202"));
    }

    @Test
    public void withoutAnActionThatReports_thereIsNoTasksPath() {
        assertNull(DOCUMENT.getPaths()
                .get(Api.TASKS_ROUTE + "/{task}"));
    }

}
