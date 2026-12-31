package br.com.wdc.cube.backend;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.wdc.framework.auth.JwtSecretFile;
import br.com.wdc.framework.auth.JwtSecretRule;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.domain.config.AppConfig;
import br.com.wdc.store.domain.StoreConfig;
import br.com.wdc.store.view.remote.host.RemoteHostBootstrap;

/**
 * The backend starts only with a JWT secret that is one ({@link JwtSecretRule}, the framework's, with the Store's own
 * example): at least 32 bytes, and none of the public texts, checked before the database opens. Without any, it uses
 * the key its work directory keeps ({@code config/jwt.secret}), made and written on the first start without one.
 */
public class BackendSecretTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Path work;

    private Path configDir;

    @Before
    public void setUp() throws Exception {
        work = folder.getRoot()
                .toPath();
        configDir = Files.createDirectories(work.resolve("config"));
    }

    @Test
    public void theExampleConfiguration_showsTheTextTheRuleRefuses() throws Exception {
        // the rule names the example's text: if the example changes, the rule has to follow
        var example = exampleConfiguration();
        var shown = Files.readAllLines(example)
                .stream()
                .filter(line -> line.replaceFirst("^[#\\s]+", "")
                        .startsWith("jwt.secret"))
                .findFirst()
                .orElseThrow();
        var text = shown.substring(shown.indexOf('=') + 1)
                .replaceFirst("#.*$", "")
                .trim()
                .replace("\"", "");
        var refused = assertThrows(IllegalStateException.class, () -> JwtSecretRule.require(text));
        assertTrue(refused.getMessage(), refused.getMessage()
                .contains("the example's"));
    }

    @Test
    public void theBackend_doesNotStart_withASecretThatIsNone_andOpensNoDatabase() throws Exception {
        var tooShort = assertThrows(IllegalStateException.class, () -> start("only-twenty-two-bytes!"));
        assertTrue(tooShort.getCause()
                .getMessage(), tooShort.getCause()
                        .getMessage()
                        .contains("shorter than 32 bytes"));
        assertEquals("nothing written to data/", List.of(), filesOf(work.resolve("data")));

        var example = assertThrows(IllegalStateException.class, () -> start("a-long-random-secret"));
        assertTrue(example.getCause()
                .getMessage(), example.getCause()
                        .getMessage()
                        .contains("the example's"));

        // the Store's own example, which the framework does not know
        var stores = assertThrows(IllegalStateException.class, () -> start(StoreConfig.PUBLIC_JWT_SECRET));
        assertTrue(stores.getCause()
                .getMessage(), stores.getCause()
                        .getMessage()
                        .contains("the example's"));
        assertEquals("nothing written to data/", List.of(), filesOf(work.resolve("data")));
    }

    @Test
    public void withoutASecret_theWorkDirectoryMakesAKeyOnce_andKeepsIt() throws Exception {
        var made = BusinessContext.jwtSecretOf(configWith(null));
        JwtSecretRule.require(made);
        var file = configDir.resolve(JwtSecretFile.FILE_NAME);
        assertEquals("written to config/jwt.secret", made, Files.readString(file)
                .trim());
        assertEquals("no temporary file left", List.of("application.toml", JwtSecretFile.FILE_NAME),
                filesOf(configDir));

        // the next start reads it: the sessions outlive a restart
        for (var none : Arrays.asList(null, "", "   ")) {
            assertEquals(String.valueOf(none), made, BusinessContext.jwtSecretOf(configWith(none)));
        }
    }

    @Test
    public void aKeyOfOneWorkDirectory_isNoOtherInstances() throws Exception {
        var refused = assertThrows(IllegalStateException.class, () -> BusinessContext.jwtSecretOf(configWith(null,
                "[cluster]", "peers = [\"http://127.0.0.1:9999\"]")));
        assertTrue(refused.getMessage(), refused.getMessage()
                .contains("cluster.peers needs security.jwt.secret"));
        assertFalse("no key made for a mesh", Files.exists(configDir.resolve(JwtSecretFile.FILE_NAME)));
    }

    @Test
    public void aGoodSecret_passesTheCheck_andNoKeyIsMade() throws Exception {
        var secret = "0123456789abcdef0123456789abcdef";
        assertEquals(secret, BusinessContext.jwtSecretOf(configWith(secret)));
        assertFalse(Files.exists(configDir.resolve(JwtSecretFile.FILE_NAME)));
    }

    /** The backend's start over the work directory, with {@code secret} configured. */
    private void start(String secret) throws Exception {
        configWith(secret);
        StoreConfig.Internals.load(work);
        try (var cleanUp = new Defer()) {
            new BusinessContext(new RemoteHostBootstrap()).configure(cleanUp);
        }
    }

    /** The work directory's configuration, with {@code secret} and the given lines after the {@code [security]} one. */
    private AppConfig configWith(String secret, String... moreLines) throws Exception {
        var lines = new ArrayList<String>();
        lines.add("[security]");
        if (secret != null) {
            lines.add("jwt.secret = \"" + secret + "\"");
        }
        lines.addAll(List.of(moreLines));
        var file = configDir.resolve("application.toml");
        Files.writeString(file, String.join("\n", lines) + "\n");
        return AppConfig.load(file);
    }

    private static List<String> filesOf(Path dir) throws Exception {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (var files = Files.list(dir)) {
            return files.map(f -> f.getFileName()
                    .toString())
                    .sorted()
                    .toList();
        }
    }

    /** The repository's {@code work/config/application.example.toml}, found from the module upwards. */
    private static Path exampleConfiguration() {
        for (var dir = Path.of("")
                .toAbsolutePath(); dir != null; dir = dir.getParent()) {
            var example = dir.resolve("work/config/application.example.toml");
            if (Files.isRegularFile(example)) {
                return example;
            }
        }
        throw new AssertionError("work/config/application.example.toml not found");
    }
}
