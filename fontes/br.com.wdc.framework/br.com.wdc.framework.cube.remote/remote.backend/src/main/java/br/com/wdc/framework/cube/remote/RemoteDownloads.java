package br.com.wdc.framework.cube.remote;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import br.com.wdc.framework.cube.Download;

/**
 * The downloads a session offered its client ({@link Download}): each one a value of a scope, written as
 * {@code {"name", "type", "url"}}, its address relative to the session's ({@code dispatcher/<id>/}):
 * {@code download/<n>?exp=<epoch seconds>&sig=<signature>}. The address is good for this session only, until it
 * expires; a scope written again after that gets a new one. At most {@link #MAX_OFFERED} are kept, the oldest let go of
 * first.
 */
final class RemoteDownloads {

    /** How long an address is good for. */
    static final long LIFETIME_SECONDS = 3600;

    /** The most downloads a session keeps offered. */
    static final int MAX_OFFERED = 100;

    private record Offered(String id, Download download, long expiresAt, String url) {
    }

    private final String sessionId;
    private final RemoteAppSecurity security;
    private final AtomicLong ids = new AtomicLong();
    private final Map<Download, Offered> byDownload = new IdentityHashMap<>();
    private final LinkedHashMap<String, Offered> byId = new LinkedHashMap<>();

    RemoteDownloads(String sessionId, RemoteAppSecurity security) {
        this.sessionId = sessionId;
        this.security = security;
    }

    /** The address of {@code download}, offered now if it was not, or offered again if its address expired. */
    synchronized String urlOf(Download download, long nowSeconds) {
        this.prune(nowSeconds);
        var offered = this.byDownload.get(download);
        if (offered != null) {
            return offered.url();
        }
        var id = Long.toString(this.ids.incrementAndGet());
        var expiresAt = nowSeconds + LIFETIME_SECONDS;
        var url = "download/" + id + "?exp=" + expiresAt + "&sig="
                + this.security.signDownload(this.sessionId, id, expiresAt);
        offered = new Offered(id, download, expiresAt, url);
        this.byDownload.put(download, offered);
        this.byId.put(id, offered);
        while (this.byId.size() > MAX_OFFERED) {
            var oldest = this.byId.values().iterator().next();
            this.forget(oldest);
        }
        return url;
    }

    /**
     * The download an address names, when its signature is this session's and it has not expired; empty otherwise —
     * a forged address, one of another session's, or one that expired.
     */
    synchronized Optional<Download> find(String id, String expiresAt, String signature, long nowSeconds) {
        long expires;
        try {
            expires = Long.parseLong(expiresAt);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        if (expires <= nowSeconds || !this.security.verifyDownload(this.sessionId, id, expires, signature)) {
            return Optional.empty();
        }
        var offered = this.byId.get(id);
        return offered == null || offered.expiresAt() != expires ? Optional.empty() : Optional.of(offered.download());
    }

    private void prune(long nowSeconds) {
        for (Iterator<Offered> it = this.byId.values().iterator(); it.hasNext();) {
            var offered = it.next();
            if (offered.expiresAt() <= nowSeconds) {
                it.remove();
                this.byDownload.remove(offered.download());
            }
        }
    }

    private void forget(Offered offered) {
        this.byId.remove(offered.id());
        this.byDownload.remove(offered.download());
    }
}
