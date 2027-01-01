package br.com.wdc.store.test.service;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.api.Api;
import br.com.wdc.store.api.product.ProductImageUpdate;
import br.com.wdc.store.domain.product.ProductRepository;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.RestSession;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * Over HTTP, the image's change asked with {@code Prefer: respond-async} is a task: answered at once, followed under
 * the API's {@code /tasks}, and answered as the change is once it is done.
 */
public class ProductImageTaskRestTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 7, 7, 7 };

    @Test
    public void aClientThatPrefersATask_followsIt_untilTheAnswer() throws Exception {
        var admin = RestSession.signIn("admin");
        var token = admin.session()
                .accessToken();
        var body = "{\"image\":\"" + Base64.getEncoder().encodeToString(PNG) + "\"}";
        var started = HTTP.send(HttpRequest.newBuilder(URI.create(env.baseUrl() + "/api/products/"
                + DBReset.FLASH_DRIVE_2GB_ID + "/image"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .header(Api.CLIENT_ID_HEADER, "client-1")
                .header(Api.PREFER_HEADER, Api.RESPOND_ASYNC)
                .PUT(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(started.body(), 202, started.statusCode());
        var location = started.headers()
                .firstValue("Location")
                .orElseThrow();
        assertTrue("under the API's base: " + location, location.startsWith("/api" + Api.TASKS_ROUTE + "/"));

        var until = System.nanoTime() + 5_000_000_000L;
        HttpResponse<String> followed;
        do {
            followed = HTTP.send(HttpRequest.newBuilder(URI.create(env.baseUrl() + location))
                    .header("Authorization", "Bearer " + token)
                    .header(Api.CLIENT_ID_HEADER, "client-1")
                    .GET()
                    .build(), HttpResponse.BodyHandlers.ofString());
        } while (followed.statusCode() == 202 && System.nanoTime() < until);
        assertEquals("the change answers no body, as without the preference", 204, followed.statusCode());
        assertArrayEquals(PNG, ProductRepository.BEAN.get()
                .fetchImage(DBReset.FLASH_DRIVE_2GB_ID));
    }

    @Test
    public void theRunnerOverRest_runsItAsATask() {
        var admin = RestSession.signIn("admin");
        var steps = new ArrayList<ProductImageUpdate.Step>();
        admin.actions().run(new ProductImageUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withImage(PNG), steps::add);
        assertArrayEquals(PNG, ProductRepository.BEAN.get()
                .fetchImage(DBReset.FLASH_DRIVE_2GB_ID));
        // a step reported between two looks is seen; one the task makes just before it is done comes as the answer
        assertTrue(steps.toString(), List.of(ProductImageUpdate.Step.CHECKING, ProductImageUpdate.Step.SAVING)
                .containsAll(steps));
    }

}
