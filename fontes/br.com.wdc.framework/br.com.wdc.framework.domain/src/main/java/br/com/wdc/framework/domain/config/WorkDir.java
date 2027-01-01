package br.com.wdc.framework.domain.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;

/**
 * Where a host finds everything it uses: an explicit <b>work directory</b>, given by {@code --workdir=<folder>} or an
 * environment variable the application names. The folder must exist; there is no default relative to the process, so
 * the same binary behaves the same wherever it is started from. Its subfolders are fixed:
 *
 * <ul>
 * <li>{@code config/} — {@code application.toml}, {@code application.local.toml} over it, and the files a host keeps
 * there ({@code jwt.secret}, {@code logback.xml})</li>
 * <li>{@code data/} — the local database and other data kept between runs</li>
 * <li>{@code log/} — the log files</li>
 * <li>{@code tmp/} — temporary files</li>
 * <li>{@code deployment/} — one subfolder per context of static files served (the web clients)</li>
 * </ul>
 *
 * Code refers to the folders through a work directory, never to a fixed path.
 */
public final class WorkDir {

    /** The argument that gives the work directory: {@code --workdir=<folder>}. */
    public static final String ARG = "--workdir=";

    /** The configuration file of {@code config/}. */
    public static final String CONFIG_FILE = "application.toml";

    private final Path dir;

    private WorkDir(Path dir) {
        this.dir = dir;
    }

    /** The work directory {@code dir}, whose folders are its fixed subfolders; nothing is read or made. */
    public static WorkDir at(Path dir) {
        return new WorkDir(Objects.requireNonNull(dir, "dir")
                .toAbsolutePath()
                .normalize());
    }

    /**
     * The work directory given by {@code args} ({@value #ARG}) or, without it, by the variable {@code envName} of
     * {@code env}.
     *
     * @throws IllegalStateException when neither gives one, or the folder does not exist
     */
    public static WorkDir of(String[] args, Map<String, String> env, String envName) {
        String given = null;
        for (var arg : args) {
            if (arg.startsWith(ARG)) {
                given = arg.substring(ARG.length());
            }
        }
        if (given == null || given.isBlank()) {
            given = env.get(envName);
        }
        if (given == null || given.isBlank()) {
            throw new IllegalStateException("No work directory: start with " + ARG + "<folder> or set " + envName);
        }
        var workDir = at(Path.of(given));
        if (!Files.isDirectory(workDir.dir)) {
            throw new IllegalStateException("The work directory does not exist: " + workDir.dir);
        }
        return workDir;
    }

    /** {@code args} without {@value #ARG}: what the host reads itself (a port). */
    public static String[] withoutArg(String[] args) {
        return Arrays.stream(args)
                .filter(arg -> !arg.startsWith(ARG))
                .toArray(String[]::new);
    }

    /**
     * Loads {@code config/}{@value #CONFIG_FILE}, with {@code application.local.toml} over it ({@link AppConfig#load}),
     * and makes {@code data/}, {@code log/} and {@code tmp/} when they are missing.
     *
     * @throws IllegalStateException when the configuration file does not exist
     */
    public AppConfig load() {
        var config = AppConfig.load(configDir().resolve(CONFIG_FILE));
        try {
            Files.createDirectories(dataDir());
            Files.createDirectories(logDir());
            Files.createDirectories(tmpDir());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return config;
    }

    public Path dir() {
        return this.dir;
    }

    public Path configDir() {
        return this.dir.resolve("config");
    }

    public Path dataDir() {
        return this.dir.resolve("data");
    }

    public Path logDir() {
        return this.dir.resolve("log");
    }

    public Path tmpDir() {
        return this.dir.resolve("tmp");
    }

    public Path deploymentDir() {
        return this.dir.resolve("deployment");
    }

    @Override
    public String toString() {
        return this.dir.toString();
    }
}
