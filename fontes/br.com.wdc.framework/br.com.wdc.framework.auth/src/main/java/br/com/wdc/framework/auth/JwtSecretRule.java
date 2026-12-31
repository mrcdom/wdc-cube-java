package br.com.wdc.framework.auth;

import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * What a {@code security.jwt.secret} must be to protect the tokens, the sessions and what an application derives from
 * it: at least {@value #MIN_BYTES} bytes, and none of the texts this framework's configurations show, which are
 * public. {@link AuthSettings} applies it, so every application that signs in gets it; one whose own configurations
 * show other examples refuses them too, with {@link #require(String, String...)}.
 */
public final class JwtSecretRule {

    /** The shortest secret accepted, in UTF-8 bytes: the key of HMAC-SHA256. */
    public static final int MIN_BYTES = 32;

    /**
     * The texts the configurations of this framework's repository show, the example's ({@code a-long-random-secret})
     * among them: public, so they protect nothing. Refused as written, spaces around them included.
     */
    static final Set<String> PUBLIC_TEXTS = Set.of("a-long-random-secret",
            "wdc-store-jwt-s3cr3t-k3y-ch4ng3-1n-pr0duct10n");

    private JwtSecretRule() {
        super();
    }

    /** Gives back {@code secret} when it follows the rule; otherwise throws, saying how to make one. */
    public static String require(String secret) {
        return require(secret, new String[0]);
    }

    /**
     * {@link #require(String)}, refusing also {@code alsoPublic}: the examples an application's own configurations
     * show.
     */
    public static String require(String secret, String... alsoPublic) {
        var howTo = ": set [security] jwt.secret in config/application.local.toml, for example with the output of "
                + "`openssl rand -hex 32`";
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("security.jwt.secret is not set" + howTo);
        }
        if (PUBLIC_TEXTS.contains(secret.trim()) || Set.of(alsoPublic)
                .contains(secret.trim())) {
            throw new IllegalStateException("security.jwt.secret is the example's, which is public" + howTo);
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_BYTES) {
            throw new IllegalStateException("security.jwt.secret is shorter than " + MIN_BYTES + " bytes" + howTo);
        }
        return secret;
    }
}
