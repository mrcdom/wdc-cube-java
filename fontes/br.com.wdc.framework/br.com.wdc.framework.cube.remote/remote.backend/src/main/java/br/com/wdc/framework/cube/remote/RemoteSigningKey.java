package br.com.wdc.framework.cube.remote;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The key that signs the remote views' session ids and addresses ({@link RemoteAppSecurity#withKey}), derived from a
 * secret every instance shares: every instance with the same configuration signs with the same key, so a page served by
 * one instance and its socket on another accept each other's session id. It is the HMAC-SHA256 of a label of the
 * application's under the secret, so the key reveals nothing about the secret, and no other key derived from the same
 * secret under another label is this one. Changing the secret, or the label, changes it.
 */
public final class RemoteSigningKey {

    private RemoteSigningKey() {
        super();
    }

    /**
     * 32 bytes, the same for the same {@code secret} and {@code label}.
     *
     * @param label what this key is for, the application's own (for instance {@code "petshop/remote-session-ids/v1"})
     * @throws IllegalStateException when the secret is missing or blank: the remote host has no key without it
     */
    public static byte[] from(String secret, String label) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("The remote host needs a secret: its signing key derives from it");
        }
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(label.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new AssertionError("HmacSHA256 not available", e);
        }
    }
}
