package br.com.wdc.cube.backend;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.wdc.framework.domain.config.AppConfig;

/** The CORS policy comes from {@code server.cors.*}, and a refusal names the section. */
public class CorsSettingsTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private AppConfig config(String server) throws Exception {
        var file = folder.newFile()
                .toPath();
        Files.writeString(file, "[server]\n" + server);
        return AppConfig.load(file);
    }

    @Test
    public void withNoKey_theDefaultOriginsGetTheHeaders_withCredentials() throws Exception {
        var cors = BackendServer.resolveCorsSettings(config(""));
        assertFalse(cors.allowAll());
        assertTrue(cors.allowCredentials());
        assertTrue(cors.allowedHosts()
                .toString(), cors.allowedHosts()
                        .contains("tauri://localhost"));
    }

    @Test
    public void theListedOrigins_replaceTheDefaults() throws Exception {
        var cors = BackendServer.resolveCorsSettings(config("""
                cors.allowedHosts = ["https://app.example.org", "*.example.com"]
                """));
        assertEquals(List.of("https://app.example.org", "*.example.com"), cors.allowedHosts());
        assertTrue(cors.allowCredentials());
    }

    @Test
    public void anyOrigin_goesWithoutCredentials_unlessTheyAreAskedFor_andThenTheStartStops() throws Exception {
        assertFalse(BackendServer.resolveCorsSettings(config("cors.allowAll = true"))
                .allowCredentials());

        var both = config("""
                cors.allowAll = true
                cors.allowCredentials = true
                """);
        var refused = assertThrows(IllegalArgumentException.class, () -> BackendServer.resolveCorsSettings(both));
        assertTrue(refused.getMessage(), refused.getMessage()
                .startsWith("server.cors: allowAll does not combine"));
    }

    @Test
    public void anEntryThatIsNoOrigin_stopsTheStart_namingTheSection() throws Exception {
        var wrong = config("""
                cors.allowedHosts = ["https://app.example.org/admin"]
                """);
        var refused = assertThrows(IllegalArgumentException.class, () -> BackendServer.resolveCorsSettings(wrong));
        assertTrue(refused.getMessage(), refused.getMessage()
                .startsWith("server.cors: Not a valid origin"));
    }
}
