package br.com.wdc.cube.backend;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.core.joran.spi.JoranException;

/**
 * Configures Logback from {@code config/logback.xml} of the work directory ({@code StoreConfig}): the file says what
 * is logged and where, and finds the work directory's {@code log/} folder in the {@code LOG_DIR} property, which this
 * sets. Without the file, the built-in configuration logs to the console only, at the same levels, and nothing is
 * written to the work directory. Must be called before any logging (at the start of {@code main}).
 */
final class LogBootstrap {

    private static final System.Logger BOOTSTRAP_LOG = System.getLogger(LogBootstrap.class.getName());

    /** The file of the work directory's configuration folder that says what is logged. */
    static final String CONFIG_FILE = "config/logback.xml";

    private LogBootstrap() {
    }

    /**
     * Configures Logback from {@code workDir/config/logback.xml}, or from the built-in configuration when there is none.
     *
     * @return the file logging follows; {@code null} for the built-in configuration
     */
    static Path initialize(Path workDir) {
        var configFile = workDir.resolve(CONFIG_FILE);
        var logDir = workDir.resolve("log");
        if (Files.isRegularFile(configFile)) {
            reconfigure(configFile.toString(), logDir, configurator -> configurator.doConfigure(configFile.toFile()));
            return configFile;
        }
        reconfigure("the built-in configuration", logDir, configurator -> configurator.doConfigure(
                new ByteArrayInputStream(BUILT_IN_LOGBACK_XML.getBytes(StandardCharsets.UTF_8))));
        return null;
    }

    private interface Configuration {
        void apply(JoranConfigurator configurator) throws JoranException;
    }

    private static void reconfigure(String source, Path logDir, Configuration configuration) {
        try {
            var context = (LoggerContext) LoggerFactory.getILoggerFactory();
            context.reset();
            context.putProperty("LOG_DIR", logDir.toString().replace("\\", "/"));
            var configurator = new JoranConfigurator();
            configurator.setContext(context);
            configuration.apply(configurator);
        } catch (JoranException e) {
            BOOTSTRAP_LOG.log(System.Logger.Level.ERROR, "[LogBootstrap] Failed to configure logback from " + source
                    + ": " + e.getMessage());
        }
    }

    /** What is logged without {@code config/logback.xml}: the console, at the levels the work directory's file has. */
    private static final String BUILT_IN_LOGBACK_XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <configuration>

                <property name="LOG_PATTERN" value="%d{HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n" />

                <!-- Console Appender -->
                <appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
                    <encoder>
                        <pattern>${LOG_PATTERN}</pattern>
                    </encoder>
                </appender>

                <!-- Javalin Logger -->
                <logger name="io.javalin" level="INFO" />

                <!-- Jetty Logger -->
                <logger name="org.eclipse.jetty" level="WARN" />

                <!-- jOOQ SQL Logger (enabled by database.logSql=true) -->
                <logger name="org.jooq.tools.LoggerListener" level="DEBUG" />

                <!-- WeDoCode Loggers -->
                <logger name="br.com.wdc" level="DEBUG" />

                <!-- Root Logger -->
                <root level="INFO">
                    <appender-ref ref="CONSOLE" />
                </root>

            </configuration>
            """;
}
