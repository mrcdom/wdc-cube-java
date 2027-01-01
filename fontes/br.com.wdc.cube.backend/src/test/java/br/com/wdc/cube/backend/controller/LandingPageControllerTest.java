package br.com.wdc.cube.backend.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.Locale;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.wdc.store.domain.StoreConfig;
import io.javalin.Javalin;

/**
 * The landing page lists what is deployed, each context with the description it gives in its {@code context.html}, in
 * the language the request asks first.
 */
public class LandingPageControllerTest {

    @Rule
    public TemporaryFolder workDir = new TemporaryFolder();

    private Javalin javalin;

    private void start(String... contexts) throws Exception {
        Files.writeString(workDir.newFolder("config")
                .toPath()
                .resolve("application.toml"), "");
        for (var context : contexts) {
            workDir.newFolder("deployment", context);
        }
        StoreConfig.Internals.load(workDir.getRoot()
                .toPath());
        javalin = Javalin.create(LandingPageController::configure)
                .start("127.0.0.1", 0);
    }

    @After
    public void tearDown() {
        if (javalin != null) {
            javalin.stop();
        }
    }

    @Test
    public void everyDeployedContext_hasItsCard_inOrder_withItsOwnDescription() throws Exception {
        start("teavm.web", "remote.shell.react");
        Files.writeString(StoreConfig.getDeploymentDir()
                .resolve("teavm.web/context.html"), "<p><strong>TeaVM</strong> in the browser.</p>\n");

        for (var path : new String[] { "/", "/index.html" }) {
            var page = get(path, null);
            assertEquals(path, 200, page.statusCode());
            assertEquals("text/html;charset=utf-8", page.headers()
                    .firstValue("Content-Type")
                    .orElse("")
                    .toLowerCase(Locale.ROOT)
                    .replace(" ", ""));
            var html = page.body();
            assertContains(html, "<html lang=\"en-US\">");
            assertContains(html, "<h1>WeDoCode — Experimental Frontends</h1>");
            var react = html.indexOf("<h2><a href=\"/remote.shell.react/index.html\">remote.shell.react</a></h2>");
            var teavm = html.indexOf("<h2><a href=\"/teavm.web/index.html\">teavm.web</a></h2>");
            assertTrue("in order: " + html, react >= 0 && react < teavm);
            assertContains(html, "<div class=\"description\"><em>No description available.</em></div>");
            assertContains(html,
                    "<div class=\"description\"><p><strong>TeaVM</strong> in the browser.</p></div>");
            // the design tokens
            assertContains(html, "--store-color-primary:");
        }
    }

    @Test
    public void theTexts_areInTheLanguageTheRequestAsksFirst() throws Exception {
        start("teavm.web");
        var html = get("/", "pt-BR,pt;q=0.9,en;q=0.8").body();
        assertContains(html, "<html lang=\"pt-BR\">");
        assertContains(html, "<h1>WeDoCode — Frontends experimentais</h1>");
        assertContains(html, "<em>Sem descrição.</em>");

        // a language the catalog does not have
        assertContains(get("/", "fr-FR").body(), "<html lang=\"en-US\">");
    }

    @Test
    public void withNoDeploymentFolder_thePageSaysSo() throws Exception {
        start();
        assertContains(get("/", null).body(), "<p class=\"no-contexts\">No frontend context available.</p>");
    }

    @Test
    public void theFirstLanguage_isTheHeadersFirstTag() {
        assertEquals("pt-BR", LandingPageController.firstLanguage("pt-BR,pt;q=0.9,en;q=0.8"));
        assertEquals("en", LandingPageController.firstLanguage(" en ;q=1"));
        assertNull(LandingPageController.firstLanguage(null));
        assertNull(LandingPageController.firstLanguage(" "));
    }

    private static void assertContains(String html, String part) {
        assertTrue(part + " in " + html, html.contains(part));
    }

    private HttpResponse<String> get(String path, String acceptLanguage) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + javalin.port() + path));
        if (acceptLanguage != null) {
            request.header("Accept-Language", acceptLanguage);
        }
        try (var http = HttpClient.newHttpClient()) {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
