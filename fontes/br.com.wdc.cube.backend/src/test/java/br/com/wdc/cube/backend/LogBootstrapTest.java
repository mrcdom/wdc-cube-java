package br.com.wdc.cube.backend;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.util.ContextInitializer;

/**
 * The backend's logging follows the work directory's {@code config/logback.xml}, which reaches the {@code log/}
 * folder through {@code LOG_DIR}; without the file it logs to the console only, and writes nothing to the work
 * directory.
 */
public class LogBootstrapTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @After
    public void restoreTheDefaultLogging() throws Exception {
        // back to what Logback does by itself, so the other tests are not affected
        var context = (LoggerContext) LoggerFactory.getILoggerFactory();
        context.reset();
        new ContextInitializer(context).autoConfig();
    }

    @Test
    public void withoutTheFile_theConsoleIsLoggedTo_andNothingIsWritten() throws Exception {
        var work = folder.getRoot()
                .toPath();

        assertNull(LogBootstrap.initialize(work));
        LoggerFactory.getLogger("probe")
                .warn("to the console");

        try (var written = Files.walk(work)) {
            assertEquals("nothing in the work directory", List.of(work), written.toList());
        }
    }

    @Test
    public void theFileInConfig_decidesWhatIsLogged_andTheLogFolderReceivesIt() throws Exception {
        var work = folder.getRoot()
                .toPath();
        var config = Files.createDirectories(work.resolve("config"));
        Files.writeString(config.resolve("logback.xml"), """
                <configuration>
                  <appender name="FILE" class="ch.qos.logback.core.FileAppender">
                    <file>${LOG_DIR}/probe.log</file>
                    <encoder><pattern>%level %logger - %msg%n</pattern></encoder>
                  </appender>
                  <root level="WARN"><appender-ref ref="FILE"/></root>
                </configuration>
                """);

        assertEquals(config.resolve("logback.xml"), LogBootstrap.initialize(work));
        var logger = LoggerFactory.getLogger("probe");
        logger.info("below the configured level");
        logger.warn("written to the file");

        var written = Files.readString(work.resolve(Path.of("log", "probe.log")));
        assertTrue(written, written.contains("WARN probe - written to the file"));
        assertFalse(written, written.contains("below the configured level"));
    }
}
