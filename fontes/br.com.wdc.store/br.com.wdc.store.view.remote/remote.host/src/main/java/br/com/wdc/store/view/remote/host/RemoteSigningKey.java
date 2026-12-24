package br.com.wdc.store.view.remote.host;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The key that signs the remote view's session ids and addresses (the key of the remote host's
 * {@code RemoteAppSecurity}), derived from the JWT secret: every instance with the same configuration signs with the
 * same key, so a page served by one instance and its socket on another accept each other's session id. HMAC-SHA256 of
 * a label of its own under the secret, so this key reveals nothing about the secret, and no other key derived from it
 * is this one. Changing the secret changes it too.
 */
public final class RemoteSigningKey {

    private static final String LABEL = "wdc-store/remote-session-ids/v1";

    private RemoteSigningKey() {
        super();
    }

    /** 32 bytes, the same for the same {@code jwtSecret}. */
    public static byte[] from(String jwtSecret) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(LABEL.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new AssertionError("HmacSHA256 not available", e);
        }
    }
}
