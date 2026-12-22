package br.com.wdc.cube.backend.supports;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.regex.Pattern;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.domain.config.AppConfig;

/**
 * The backend's {@code [security] jwt.secret}: the one configured ({@code application.toml},
 * {@code application.local.toml}, or what the container's entrypoint writes from its environment); when there is none,
 * a new random one — {@value #SECRET_BYTES} bytes from {@link SecureRandom}, in hex — written into the
 * {@code application.local.toml} next to the configuration (inside its {@code [security]} table, or in a new one), which
 * git ignores. The next starts read it there, so the sessions and tokens made before go on being accepted.
 * <p>
 * A secret generated here is this instance's alone: the backend does not ask for one with {@code cluster.peers}, whose
 * instances must all have the same one configured.
 */
public final class JwtSecretSupport {

    private static final Log LOG = Log.getLogger(JwtSecretSupport.class);

    /** The size of a generated secret, in bytes: the key of HMAC-SHA256. */
    public static final int SECRET_BYTES = 32;

    private static final String LOCAL_FILE = "application.local.toml";

    private static final SecureRandom RANDOM = new SecureRandom();

    private JwtSecretSupport() {
        super();
    }

    /**
     * The configured {@code security.jwt.secret}, trimmed; when it is absent or blank, a new one, written to the local
     * configuration with a warning in the log.
     *
     * @throws UncheckedIOException when the local configuration cannot be written: a secret that would not survive the
     *                              restart is not used
     */
    public static String ensure(AppConfig config) {
        var configured = config.get("security.jwt.secret");
        if (configured != null && !configured.isBlank()) {
            return configured.trim();
        }

        var secret = newSecret();
        var lines = "# JWT secret, generated on the first start: every instance of a mesh has the same one\n"
                + "jwt.secret = \"" + secret + "\"\n";
        Path localToml = config.getConfigFilePath()
                .resolveSibling(LOCAL_FILE);
        try {
            var text = Files.exists(localToml) ? Files.readString(localToml) : "";
            var table = Pattern.compile("(?m)^\\[security\\][ \\t]*$")
                    .matcher(text);
            if (table.find()) {
                var rest = table.end() < text.length() ? text.substring(table.end() + 1) : "";
                text = text.substring(0, table.end()) + "\n" + lines + withoutJwtSecret(rest);
            } else {
                text = text + (text.isEmpty() || text.endsWith("\n") ? "" : "\n") + "\n[security]\n" + lines;
            }
            Files.writeString(localToml, text);
        } catch (IOException e) {
            throw new UncheckedIOException("No security.jwt.secret was set, and the one generated could not be "
                    + "written to " + localToml, e);
        }
        LOG.warn("No security.jwt.secret was set: a new random one was generated and written to {}. Instances that "
                + "accept each other's tokens need the same one", localToml);
        return secret;
    }

    /** A new random secret: {@value #SECRET_BYTES} bytes, in hex. */
    static String newSecret() {
        var bytes = new byte[SECRET_BYTES];
        RANDOM.nextBytes(bytes);
        return HexFormat.of()
                .formatHex(bytes);
    }

    /**
     * What follows the {@code [security]} header, without any {@code jwt.secret} of that table: none of them was in
     * force, or no secret would be missing, and one that came after the new secret would win over it on the next start.
     */
    private static String withoutJwtSecret(String rest) {
        var nextTable = Pattern.compile("(?m)^[ \\t]*\\[")
                .matcher(rest);
        var end = nextTable.find() ? nextTable.start() : rest.length();
        var table = rest.substring(0, end);
        return table.replaceAll("(?m)^[ \\t]*jwt\\.secret[ \\t]*=[^\\r\\n]*(\\R|\\z)", "") + rest.substring(end);
    }
}
