package br.com.wdc.framework.cube.remote;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import br.com.wdc.framework.commons.codec.Base62;
import br.com.wdc.framework.commons.security.ChannelCrypto;

/**
 * What the remote host signs: session ids and the addresses it returns for the history.
 *
 * <p>
 * The signature is HMAC-SHA256 with a key only the server has, cut to 16 bytes and written in Base62. A client cannot
 * make a session id or an address of its own that the host accepts. The key comes from the configuration, so that a
 * restart, or another instance with the same key, accepts what was signed before.
 * </p>
 *
 * <p>
 * Each application module has its own instance — no shared global state.
 * </p>
 */
public final class RemoteAppSecurity {

    private static final int SIGNATURE_LENGTH = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final byte[] signingKey;

    private RemoteAppSecurity(byte[] signingKey) {
        if (signingKey == null || signingKey.length < 32) {
            throw new IllegalArgumentException("The remote signing key must have at least 32 bytes");
        }
        this.signingKey = signingKey.clone();
    }

    /** With the given key (at least 32 bytes). */
    public static RemoteAppSecurity withKey(byte[] signingKey) {
        return new RemoteAppSecurity(signingKey);
    }

    /** How many characters of a session id go to the logs. */
    static final int LOG_NAME_LENGTH = 8;

    /**
     * A session id as it goes to the logs: the first characters of its random part, then {@code …}, enough to tell sessions
     * apart. The whole id opens the
     * session — whoever reads it from a log could open a socket to it and take it.
     */
    public static String logName(String sessionId) {
        if (sessionId == null) {
            return "-";
        }
        var dot = sessionId.indexOf('.');
        var random = dot < 0 ? sessionId : sessionId.substring(0, dot);
        return random.substring(0, Math.min(random.length(), LOG_NAME_LENGTH)) + "…";
    }

    /**
     * With the key as the configuration writes it: Base64 URL-safe, at least 32 bytes.
     *
     * @param setting the name of the setting it came from, which the refusal names (never the key itself)
     * @throws IllegalStateException if it is blank, or is not the Base64 URL-safe text of at least 32 bytes
     */
    public static RemoteAppSecurity withEncodedKey(String encoded, String setting) {
        if (encoded == null || encoded.isBlank()) {
            throw new IllegalStateException("The remote signing key is not configured (" + setting + ")");
        }
        try {
            return new RemoteAppSecurity(Base64.getUrlDecoder().decode(encoded.trim()));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("The remote signing key (" + setting
                    + ") must be Base64 URL-safe (- and _ in place of + and /) of at least 32 bytes", invalid);
        }
    }

    /** A new random key, Base64 URL-safe, for the configuration. */
    public static String newEncodedKey() {
        var key = new byte[32];
        RANDOM.nextBytes(key);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(key);
    }

    // :: Session ids

    /** A new session id: 32 random bytes and their signature, {@code base62(random) + "." + signature}. */
    public String newSessionId() {
        var random = new byte[32];
        RANDOM.nextBytes(random);
        var part1 = Base62.BEAN.encodeToString(random);
        return part1 + "." + signFor(SESSION_ID, part1);
    }

    /** Whether the text is a session id this host (or one with the same key) made. */
    public boolean isSessionId(String sessionId) {
        if (sessionId == null) {
            return false;
        }
        var dot = sessionId.indexOf('.');
        if (dot <= 0 || dot != sessionId.lastIndexOf('.')) {
            return false;
        }
        return verifyFor(SESSION_ID, sessionId.substring(0, dot), sessionId.substring(dot + 1));
    }

    /** The most characters a route has: the Base62 of 32 bytes takes 43 at most. */
    private static final int MAX_ROUTE_LENGTH = 64;

    /**
     * The route of a session id: its random part, before the dot, which the socket's path and a download's address carry
     * and a proxy hashes to keep the session on one instance. It opens nothing: the session is taken with the whole id,
     * signature included, which the client sends in the handshake and no path carries. {@code null} when the text is no
     * session id's shape.
     */
    public static String routeOf(String sessionId) {
        if (sessionId == null) {
            return null;
        }
        var dot = sessionId.indexOf('.');
        if (dot <= 0 || dot != sessionId.lastIndexOf('.')) {
            return null;
        }
        var route = sessionId.substring(0, dot);
        return isRoute(route) ? route : null;
    }

    /** Whether the text has a route's shape: Base62, not empty, at most {@value #MAX_ROUTE_LENGTH} characters. */
    public static boolean isRoute(String route) {
        if (route == null || route.isEmpty() || route.length() > MAX_ROUTE_LENGTH) {
            return false;
        }
        for (int i = 0; i < route.length(); i++) {
            var c = route.charAt(i);
            if (!(c >= '0' && c <= '9' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z')) {
                return false;
            }
        }
        return true;
    }

    /**
     * The session id whose route is {@code route}: the host signs the route again. For a lookup only, by an address whose
     * own signature authorizes it (a download's); never to accept a client, which proves the session with the whole id.
     */
    public String sessionIdOfRoute(String route) {
        return isRoute(route) ? route + "." + signFor(SESSION_ID, route) : null;
    }

    // :: Signatures

    /** What a session id's signature is for. */
    private static final String SESSION_ID = "session-id";
    /** What an address's signature is for. */
    private static final String ADDRESS = "address";

    /** The signature of an address the host sends ({@code uri}), which comes back to navigate. */
    public String signAddress(String address) {
        return signFor(ADDRESS, address);
    }

    /** Whether {@code signature} is the signature of the address, compared in constant time. */
    public boolean verifyAddress(String address, String signature) {
        return verifyFor(ADDRESS, address, signature);
    }

    /** What a download address's signature is for. */
    private static final String DOWNLOAD = "download";

    /**
     * The signature of a download's address: the session, the download's id in it and when the address expires (epoch
     * seconds). An address is good only for the session that offered it, and only until then.
     */
    public String signDownload(String sessionId, String downloadId, long expiresAt) {
        return signFor(DOWNLOAD, sessionId + "\n" + downloadId + "\n" + expiresAt);
    }

    /** Whether {@code signature} is the signature of the download's address, compared in constant time. */
    public boolean verifyDownload(String sessionId, String downloadId, long expiresAt, String signature) {
        return verifyFor(DOWNLOAD, sessionId + "\n" + downloadId + "\n" + expiresAt, signature);
    }

    /**
     * The signature of a text for one purpose: HMAC-SHA256 of {@code purpose + "\n" + content}, its first 16 bytes, in
     * Base62. The purpose keeps what is signed for one use from passing for another: an address the host signed is
     * never a session id.
     */
    private String signFor(String purpose, String content) {
        var mac = ChannelCrypto.hmacSha256(signingKey, (purpose + "\n" + content).getBytes(StandardCharsets.UTF_8));
        return Base62.BEAN.encodeToString(Arrays.copyOf(mac, SIGNATURE_LENGTH));
    }

    private boolean verifyFor(String purpose, String content, String signature) {
        if (content == null || signature == null) {
            return false;
        }
        var expected = signFor(purpose, content).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.UTF_8));
    }
}
