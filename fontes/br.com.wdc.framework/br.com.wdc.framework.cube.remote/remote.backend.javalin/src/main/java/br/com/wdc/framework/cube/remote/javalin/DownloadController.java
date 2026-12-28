package br.com.wdc.framework.cube.remote.javalin;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.Download;
import br.com.wdc.framework.cube.remote.RemoteApplication;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;

/**
 * Serves the downloads a session's scopes offered ({@link Download}), at the address the host wrote for each one:
 * {@code GET /dispatcher/<route>/download/<n>?exp=…&sig=…}, under each context path too. The route (of the session's
 * id, {@link br.com.wdc.framework.cube.remote.RemoteAppSecurity#routeOf}) finds the session, and the signature, its
 * session's, gives the file: the address is good for its session only, until it expires; any other answers 404, and so
 * does a session that is gone. The path starts with the socket's, so a load balancer that routes a session's socket by
 * it routes its downloads with it.
 *
 * <p>
 * The answer is never cached, never sniffed for another type, and runs nothing: a file a user sent, served back, cannot
 * act as the page ({@code Content-Security-Policy: sandbox}). Once its body is written whole, the download is
 * fetched ({@link Download#fetched}): a {@link br.com.wdc.framework.cube.DownloadProp} that held it empties. A write
 * cut short leaves it offered, for the client to fetch again.
 * </p>
 */
public final class DownloadController {

    private static final Log LOG = Log.getLogger(DownloadController.class);

    private final RemoteApplicationRegistry<? extends RemoteApplication> registry;

    public DownloadController(RemoteApplicationRegistry<? extends RemoteApplication> registry) {
        this.registry = registry;
    }

    /** Registers the route at the root and under each context path. */
    public void configure(JavalinConfig config, String... contextPaths) {
        config.routes.get("/dispatcher/{route}/download/{download}", this::handle);
        for (String ctx : contextPaths) {
            config.routes.get("/" + ctx + "/dispatcher/{route}/download/{download}", this::handle);
        }
    }

    private void handle(Context ctx) {
        IndexHtmlController.noCache(ctx);
        ctx.header("X-Content-Type-Options", "nosniff");
        // the route finds the session; the address's own signature, the session's, is what gives the file
        var appId = this.registry.getSecurity()
                .sessionIdOfRoute(ctx.pathParam("route"));
        var app = appId == null ? null : this.registry.get(appId);
        var download = app == null ? null
                : app.getRemote()
                        .findDownload(ctx.pathParam("download"), ctx.queryParam("exp"), ctx.queryParam("sig"))
                        .orElse(null);
        if (download == null) {
            ctx.status(404).result("");
            return;
        }
        byte[] content;
        try {
            content = download.content();
        } catch (Exception e) {
            LOG.error("The download " + download.name() + " could not be read", e);
            ctx.status(500).result("");
            return;
        }
        ctx.header("Content-Security-Policy", "sandbox; default-src 'none'");
        ctx.header("Content-Disposition", disposition(download));
        ctx.contentType(download.type().isBlank() ? "application/octet-stream" : download.type());
        // the body is written here, not left to Javalin after the handler: the download is fetched only once the
        // client took it whole, and one cut short stays offered
        var res = ctx.res();
        res.setContentLengthLong(content.length);
        try {
            var out = res.getOutputStream();
            out.write(content);
            out.flush();
        } catch (IOException e) {
            LOG.debug("The download " + download.name() + " was cut short: " + e.getMessage());
            return;
        }
        app.getRemote()
                .downloadFetched(download);
    }

    /** {@code attachment} or {@code inline}, with the name in ASCII and, for any other, in UTF-8 (RFC 6266). */
    static String disposition(Download download) {
        var name = download.name();
        var ascii = name.replaceAll("[^\\x20-\\x7e]|[\"\\\\]", "_");
        var encoded = URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
        return (download.isInline() ? "inline" : "attachment") + "; filename=\"" + ascii + "\"; filename*=UTF-8''"
                + encoded;
    }
}
