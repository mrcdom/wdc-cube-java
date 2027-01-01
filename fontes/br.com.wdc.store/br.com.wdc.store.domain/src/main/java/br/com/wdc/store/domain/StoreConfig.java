package br.com.wdc.store.domain;

import java.nio.file.Path;
import java.util.Map;

import br.com.wdc.framework.domain.config.AppConfig;
import br.com.wdc.framework.domain.config.WorkDir;

/**
 * Where a WDC Store host (the backend, Vaadin, SWT) finds everything it uses: the framework's {@link WorkDir}, given by
 * {@code --workdir=<folder>} or the {@value #WORKDIR_ENV} variable, and the Store's settings read from its
 * configuration. In development the work directory is the repository's {@code work/}. Code refers to the folders
 * through this class, never to a fixed {@code work/...} path.
 */
public final class StoreConfig {

    /** The argument that gives the work directory: {@code --workdir=<folder>}. */
    public static final String WORKDIR_ARG = WorkDir.ARG;

    /** The environment variable that gives the work directory, when the argument is absent. */
    public static final String WORKDIR_ENV = "STORE_WORKDIR";

    /**
     * A {@code security.jwt.secret} the Store's configurations once showed: public in the repository's history, so its
     * hosts refuse it with the framework's own examples ({@code JwtSecretRule.require(secret, PUBLIC_JWT_SECRET)}).
     */
    public static final String PUBLIC_JWT_SECRET = "wdc-store-jwt-s3cr3t-k3y-ch4ng3-1n-pr0duct10n";

    private static WorkDir workDir;

    private static AppConfig config;

    private static String jwtSecret;

    private static int authRequestsPerMinute = 60;

    private static int refreshTokenTtlDays = 7;

    private StoreConfig() {
        super();
    }

    /**
     * The work directory given by {@code args} ({@value #WORKDIR_ARG}) or, without it, by {@code env}
     * ({@value #WORKDIR_ENV}).
     *
     * @throws IllegalStateException when neither gives one, or the folder does not exist
     */
    public static Path resolveWorkDir(String[] args, Map<String, String> env) {
        return WorkDir.of(args, env, WORKDIR_ENV)
                .dir();
    }

    /** The arguments without {@value #WORKDIR_ARG}: what the host reads itself (the port, for the backend). */
    public static String[] withoutWorkDir(String[] args) {
        return WorkDir.withoutArg(args);
    }

    /** The configuration loaded from the work directory ({@link Internals#load}). */
    public static AppConfig getConfig() {
        return config;
    }

    public static Path getWorkDir() {
        return workDir == null ? null : workDir.dir();
    }

    public static Path getConfigDir() {
        return workDir == null ? null : workDir.configDir();
    }

    public static Path getDataDir() {
        return workDir == null ? null : workDir.dataDir();
    }

    public static Path getLogDir() {
        return workDir == null ? null : workDir.logDir();
    }

    public static Path getTmpDir() {
        return workDir == null ? null : workDir.tmpDir();
    }

    public static Path getDeploymentDir() {
        return workDir == null ? null : workDir.deploymentDir();
    }

    public static String getJwtSecret() {
        return jwtSecret;
    }

    /** Requests to {@code /api/auth} (challenge, login, refresh) per client address and minute; {@code 0} = no limit. */
    public static int getAuthRequestsPerMinute() {
        return authRequestsPerMinute;
    }

    /**
     * How long a refresh token renews its session, in days, counted from the end of the access token it came with
     * ({@code security.refresh.token.ttl.days}, 7 by default).
     */
    public static int getRefreshTokenTtlDays() {
        return refreshTokenTtlDays;
    }

    public static class Internals {

        private Internals() {
            super();
        }

        /** Points every folder at the subfolders of {@code dir}, without reading any configuration. */
        public static void setWorkDir(Path dir) {
            StoreConfig.workDir = WorkDir.at(dir);
        }

        public static void setJwtSecret(String secret) {
            StoreConfig.jwtSecret = secret;
        }

        public static void setAuthRequestsPerMinute(int limit) {
            StoreConfig.authRequestsPerMinute = limit;
        }

        /** Refuses a life of less than a day: a refresh token that does not outlive its access token renews nothing. */
        public static void setRefreshTokenTtlDays(int days) {
            if (days < 1) {
                throw new IllegalStateException("security.refresh.token.ttl.days must be at least 1, not " + days);
            }
            StoreConfig.refreshTokenTtlDays = days;
        }

        /**
         * Loads {@code config/application.toml} of {@code dir} and points every folder at it; {@code data/},
         * {@code log/} and {@code tmp/} are created when missing ({@link WorkDir#load}).
         */
        public static AppConfig load(Path dir) {
            setWorkDir(dir);
            var loaded = workDir.load();
            StoreConfig.config = loaded;
            setJwtSecret(loaded.get("security.jwt.secret"));
            setAuthRequestsPerMinute(loaded.getInt("security.auth.requestsPerMinute", 60));
            setRefreshTokenTtlDays(loaded.getInt("security.refresh.token.ttl.days", 7));
            return loaded;
        }
    }

}
