package br.com.wdc.cube.backend.supports;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.wdc.framework.domain.config.AppConfig;

/**
 * The JWT secret generated on the first start: written to the local configuration, found there by the next starts; a
 * configured one wins, and is never written over.
 */
public class JwtSecretSupportTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Path applicationToml;

    private Path localToml;

    @Before
    public void setUp() throws Exception {
        var config = folder.newFolder("config")
                .toPath();
        applicationToml = config.resolve("application.toml");
        Files.writeString(applicationToml, "[server]\nport = 8080\n");
        localToml = config.resolve("application.local.toml");
    }

    @Test
    public void withNoSecret_aStrongOneIsGenerated_andTheNextStartsReadIt() throws Exception {
        var secret = start();
        assertEquals("32 bytes, in hex", 2 * JwtSecretSupport.SECRET_BYTES, secret.length());
        assertTrue(secret, secret.matches("[0-9a-f]+"));
        assertTrue("kept in the local configuration", Files.readString(localToml)
                .contains(secret));

        assertEquals("the next start finds it", secret, start());
        assertEquals(secret, start());
    }

    @Test
    public void aGeneratedSecret_isNewEachTime() {
        assertNotEquals(JwtSecretSupport.newSecret(), JwtSecretSupport.newSecret());
    }

    @Test
    public void aConfiguredSecret_wins_andNothingIsWritten() throws Exception {
        Files.writeString(applicationToml, "[security]\njwt.secret = \"" + "c".repeat(40) + "\"\n");

        assertEquals("c".repeat(40), start());
        assertFalse(Files.exists(localToml));
    }

    @Test
    public void aSecretLeftBlank_isFilledInOnce_andNothingElseChanges() throws Exception {
        Files.writeString(localToml, """
                [security]
                # the sessions' secret
                jwt.secret = ""
                auth.requestsPerMinute = 30

                [elsewhere]
                jwt.secret = ""
                """);

        var secret = start();
        assertFalse(secret.isBlank());
        assertEquals("the next start finds it", secret, start());

        var config = AppConfig.load(applicationToml);
        assertEquals(30, config.getInt("security.auth.requestsPerMinute", 0));
        assertEquals("another table's is its own", "", config.get("elsewhere.jwt.secret"));
    }

    /** What the starts before left: secrets that never were in force, over the blank one that won. */
    @Test
    public void secretsLeftOverABlankOne_doNotComeBack() throws Exception {
        Files.writeString(localToml, """
                [security]
                jwt.secret = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                jwt.secret = ""
                """);

        var secret = start();
        assertEquals(secret, start());
        assertFalse(Files.readString(localToml)
                .contains("aaaa"));
    }

    /** A start of the backend over the work directory: the secret it signs with. */
    private String start() {
        return JwtSecretSupport.ensure(AppConfig.load(applicationToml));
    }
}
