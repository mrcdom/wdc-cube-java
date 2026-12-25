package br.com.wdc.cube.backend.supports;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.domain.config.AppConfig;

/**
 * The backend's {@code [security] jwt.secret}: the one configured ({@code application.toml},
 * {@code application.local.toml}, or what the container's entrypoint writes from its environment); when there is none,
 * the work directory's own, kept in {@code config/}{@value #FILE_NAME}, which git ignores — made on the first start:
 * {@value #SECRET_BYTES} bytes from {@link SecureRandom}, in Base64. The next starts read it there, so the sessions and
 * tokens made before go on being accepted.
 * <p>
 * A secret generated here is this instance's alone: the backend does not ask for one with {@code cluster.peers}, whose
 * instances must all have the same one configured.
 */
public final class JwtSecretSupport {

    private static final Log LOG = Log.getLogger(JwtSecretSupport.class);

    /** The size of a generated secret, in bytes. */
    public static final int SECRET_BYTES = 48;

    /** The file of the configuration folder that keeps the work directory's own secret. */
    public static final String FILE_NAME = "jwt.secret";

    private static final SecureRandom RANDOM = new SecureRandom();

    private JwtSecretSupport() {
        super();
    }

    /**
     * The configured {@code security.jwt.secret}, trimmed; when it is absent or blank, the work directory's own
     * ({@link #ofConfigFolder}).
     *
     * @throws UncheckedIOException when the secret cannot be kept: one that would not survive the restart is not used
     */
    public static String ensure(AppConfig config) {
        var configured = config.get("security.jwt.secret");
        if (configured != null && !configured.isBlank()) {
            return configured.trim();
        }
        return ofConfigFolder(config.getConfigFilePath()
                .getParent());
    }

    /**
     * The secret {@code configDir}/{@value #FILE_NAME} holds; when there is no such file, a new one ({@link #newSecret})
     * written there — on disk before it is used, readable by its owner only where the file system has POSIX
     * permissions. The file appears at once, whole, and only if there was none: two starts at once keep the one written
     * first.
     *
     * @throws IllegalStateException when the name is taken by something that is not a file
     * @throws UncheckedIOException  when the file cannot be read or written
     */
    public static String ofConfigFolder(Path configDir) {
        var file = configDir.resolve(FILE_NAME);
        try {
            if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                return read(file);
            }
            var secret = newSecret();
            // named after the file, so the ignore rule that keeps it out of version control keeps this one out too
            var temp = Files.createTempFile(configDir, FILE_NAME + ".", ".tmp");
            try {
                try {
                    Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-------"));
                } catch (UnsupportedOperationException noPosix) {
                    // a file system without POSIX permissions keeps the folder's
                }
                try (var channel = FileChannel.open(temp, StandardOpenOption.WRITE,
                        StandardOpenOption.TRUNCATE_EXISTING)) {
                    channel.write(ByteBuffer.wrap((secret + "\n").getBytes(StandardCharsets.UTF_8)));
                    channel.force(true);
                }
                try {
                    // a link fails when the name is taken, where a move would replace a file another start just wrote
                    Files.createLink(file, temp);
                } catch (FileAlreadyExistsException another) {
                    return read(file);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
            LOG.warn("No security.jwt.secret was set: a new random one was generated and kept in {}. Instances that "
                    + "accept each other's tokens need the same one, configured", file);
            return secret;
        } catch (IOException e) {
            throw new UncheckedIOException("No security.jwt.secret was set, and the one of " + file
                    + " could not be kept", e);
        }
    }

    /** A new random secret: {@value #SECRET_BYTES} bytes, in Base64. */
    static String newSecret() {
        var bytes = new byte[SECRET_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getEncoder()
                .encodeToString(bytes);
    }

    private static String read(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException(file + " is not a file: remove it, or set security.jwt.secret");
        }
        return Files.readString(file)
                .trim();
    }
}
