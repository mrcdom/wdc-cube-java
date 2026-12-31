package br.com.wdc.framework.domain.config;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.util.Map;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** A work directory is given, never guessed, and its folders are its fixed subfolders. */
public class WorkDirTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void theArgument_winsOverTheVariable_andTheFoldersAreFixed() throws Exception {
        var byArg = temp.newFolder("by-arg").toPath();
        var byEnv = temp.newFolder("by-env").toPath();

        var dir = WorkDir.of(new String[] { "8080", "--workdir=" + byArg }, Map.of("APP_WORKDIR", byEnv.toString()),
                "APP_WORKDIR");

        assertEquals(byArg.toRealPath(), dir.dir()
                .toRealPath());
        assertEquals(dir.dir()
                .resolve("config"), dir.configDir());
        assertEquals(dir.dir()
                .resolve("deployment"), dir.deploymentDir());
        assertEquals(byEnv.toRealPath(), WorkDir.of(new String[0], Map.of("APP_WORKDIR", byEnv.toString()),
                "APP_WORKDIR")
                .dir()
                .toRealPath());
        assertArrayEquals(new String[] { "8080" }, WorkDir.withoutArg(new String[] { "8080", "--workdir=" + byArg }));
    }

    @Test
    public void noneGiven_orOneThatIsNoFolder_isRefused() {
        var none = assertThrows(IllegalStateException.class, () -> WorkDir.of(new String[0], Map.of(), "APP_WORKDIR"));
        assertTrue(none.getMessage(), none.getMessage()
                .contains("APP_WORKDIR"));
        assertThrows(IllegalStateException.class,
                () -> WorkDir.of(new String[] { "--workdir=" + temp.getRoot() + "/missing" }, Map.of(), "APP_WORKDIR"));
    }

    @Test
    public void load_readsTheConfigurationWithTheLocalFileOverIt_andMakesTheFoldersKeptBetweenRuns() throws Exception {
        var root = temp.newFolder("work").toPath();
        Files.createDirectories(root.resolve("config"));
        Files.writeString(root.resolve("config/application.toml"), "[server]\nport = 8080\nname = \"main\"\n");
        Files.writeString(root.resolve("config/application.local.toml"), "[server]\nport = 9090\n");

        var config = WorkDir.at(root)
                .load();

        assertEquals(9090, config.getInt("server.port", 0));
        assertEquals("main", config.get("server.name"));
        assertTrue(Files.isDirectory(root.resolve("data")));
        assertTrue(Files.isDirectory(root.resolve("log")));
        assertTrue(Files.isDirectory(root.resolve("tmp")));
    }
}
