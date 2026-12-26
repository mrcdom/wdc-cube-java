package br.com.wdc.store.view.remote.host;

/**
 * The key that signs the store's remote view session ids and addresses: the framework's
 * ({@link br.com.wdc.framework.cube.remote.RemoteSigningKey}) under the store's label, derived from the JWT secret.
 */
public final class RemoteSigningKey {

    private static final String LABEL = "wdc-store/remote-session-ids/v1";

    private RemoteSigningKey() {
        super();
    }

    /**
     * 32 bytes, the same for the same {@code jwtSecret}.
     *
     * @throws IllegalStateException without a secret: the remote host's signing key derives from it
     */
    public static byte[] from(String jwtSecret) {
        try {
            return br.com.wdc.framework.cube.remote.RemoteSigningKey.from(jwtSecret, LABEL);
        } catch (IllegalStateException missing) {
            throw new IllegalStateException("The remote host needs security.jwt.secret: its signing key derives from it");
        }
    }
}
