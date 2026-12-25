package br.com.wdc.framework.cube.remote.javalin;

import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;

/**
 * Keeps the SPA entrypoint (index.html) out of every cache, so a deploy reaches the next page load.
 * <p>
 * The page carries no session id: each page asks for its own ({@link SessionInitController}) when its tab holds none,
 * so two pages that load at the same instant never share one.
 */
public final class IndexHtmlController {

    /**
     * Keeps {@code /index.html}, and {@code /<context>/index.html} of each of {@code contextPaths} (the contexts of a
     * remote client), out of caches, so a deploy reaches the next load.
     */
    public void configure(JavalinConfig config, String... contextPaths) {
        config.routes.before("/index.html", IndexHtmlController::handle);
        for (String ctx : contextPaths) {
            config.routes.before("/" + ctx + "/index.html", IndexHtmlController::handle);
        }
    }

    private static void handle(Context ctx) {
        noCache(ctx);
    }

    /**
     * The headers that keep an answer out of every cache: the page's, and the session id's
     * ({@link SessionInitController}).
     */
    static void noCache(Context ctx) {
        ctx.res().setHeader("Cache-Control", "no-cache, no-store");
        ctx.res().setHeader("Pragma", "no-cache");
        ctx.res().setDateHeader("Expires", 0);
    }
}
