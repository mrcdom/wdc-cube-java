package br.com.wdc.cube.backend.supports;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.wdc.framework.domain.config.AppConfig;

/**
 * The JWT secret generated on the first start: kept in a file of its own, found there by the next starts; a configured
 * one wins, and nothing is written.
 */
public class JwtSecretSupportTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Path configDir;

    private Path applicationToml;

    private Path secretFile;

    @Before
    public void setUp() throws Exception {
        configDir = folder.newFolder("config")
                .toPath();
        applicationToml = configDir.resolve("application.toml");
        Files.writeString(applicationToml, "[server]\nport = 8080\n");
        secretFile = configDir.resolve(JwtSecretSupport.FILE_NAME);
    }

    @Test
    public void withNoSecret_aStrongOneIsGenerated_keptForItsOwnerOnly_andTheNextStartsReadIt() throws Exception {
        var secret = start();
        assertEquals("48 bytes", JwtSecretSupport.SECRET_BYTES, Base64.getDecoder()
                .decode(secret).length);
        assertEquals(secret, Files.readString(secretFile)
                .trim());
        if (!System.getProperty("os.name")
                .startsWith("Windows")) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(secretFile)));
        }
        try (var left = Files.list(configDir)) {
            assertFalse("no temporary file is left", left.anyMatch(p -> p.getFileName()
                    .toString()
                    .endsWith(".tmp")));
        }

        assertEquals("the next start finds it", secret, start());
    }

    @Test
    public void aGeneratedSecret_isNewEachTime() {
        assertNotEquals(JwtSecretSupport.newSecret(), JwtSecretSupport.newSecret());
    }

    @Test
    public void aConfiguredSecret_wins_andNothingIsWritten() throws Exception {
        Files.writeString(applicationToml, "[security]\njwt.secret = \"" + "c".repeat(40) + "\"\n");

        assertEquals("c".repeat(40), start());
        assertFalse(Files.exists(secretFile));
    }

    @Test
    public void startsAtOnce_allKeepTheSameSecret() throws Exception {
        int starts = 8;
        var barrier = new CyclicBarrier(starts);
        var pool = Executors.newFixedThreadPool(starts);
        try {
            var answers = new ArrayList<Future<String>>();
            for (int i = 0; i < starts; i++) {
                answers.add(pool.submit((Callable<String>) () -> {
                    barrier.await();
                    return JwtSecretSupport.ofConfigFolder(configDir);
                }));
            }
            var secrets = new HashSet<String>();
            for (var answer : answers) {
                secrets.add(answer.get());
            }
            assertEquals(1, secrets.size());
            assertTrue(secrets.contains(Files.readString(secretFile)
                    .trim()));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void aFolderWhereTheFileShouldBe_stopsTheStart() throws Exception {
        Files.createDirectory(secretFile);
        assertThrows(IllegalStateException.class, this::start);
    }

    /** A start of the backend over the work directory: the secret it signs with. */
    private String start() {
        return JwtSecretSupport.ensure(AppConfig.load(applicationToml));
    }
}
