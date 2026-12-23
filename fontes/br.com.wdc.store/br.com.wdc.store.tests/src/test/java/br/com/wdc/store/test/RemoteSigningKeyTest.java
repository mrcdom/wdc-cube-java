package br.com.wdc.store.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.wdc.framework.commons.net.TrustedProxies;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.store.domain.StoreConfig;
import br.com.wdc.store.view.remote.host.RemoteHostBootstrap;

import io.javalin.Javalin;

/**
 * The key that signs the remote sessions, generated on the first start: the next starts find it in the local
 * configuration, and accept what was signed before.
 */
public class RemoteSigningKeyTest {

    @Rule
    public TemporaryFolder workDir = new TemporaryFolder();

    private Path localToml;

    @Before
    public void setUp() throws Exception {
        var config = workDir.newFolder("config").toPath();
        Files.writeString(config.resolve("application.toml"), "[server]\nport = 8080\n");
        localToml = config.resolve("application.local.toml");
    }

    @Test
    public void withNoLocalConfiguration_theKeyLasts() {
        assertEquals(start(), start());
    }

    @Test
    public void aKeyLeftBlank_isFilledInOnce_andNothingElseChanges() throws Exception {
        Files.writeString(localToml, """
                [remote]
                # the key of the remote sessions
                signingKey = ""
                other = "kept"

                [elsewhere]
                signingKey = ""
                """);

        var key = start();
        assertFalse(key.isBlank());
        assertEquals("the next start finds it", key, start());

        var config = StoreConfig.getConfig();
        assertEquals("kept", config.get("remote.other"));
        assertEquals("another table's is its own", "", config.get("elsewhere.signingKey"));
    }

    /** What the starts before left: keys that never were in force, over the blank one that won. */
    @Test
    public void keysLeftOverABlankOne_doNotComeBack() throws Exception {
        Files.writeString(localToml, """
                [remote]
                signingKey = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
                signingKey = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB"
                signingKey = ""
                """);

        assertEquals(start(), start());
    }

    /** Starts the host over the work directory; the key it signs with, as the configuration keeps it. */
    private String start() {
        StoreConfig.Internals.load(workDir.getRoot().toPath());
        Javalin.create(config -> RemoteHostBootstrap.configure(config, TrustedProxies.NONE));
        StoreConfig.Internals.load(workDir.getRoot().toPath());
        var key = StoreConfig.getConfig()
                .get("remote.signingKey");
        assertNotNull("it is a key", RemoteAppSecurity.withEncodedKey(key, "remote.signingKey"));
        return key;
    }
}
