package br.com.wdc.cube.backend.controller;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.store.domain.StoreConfig;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;

/**
 * Endpoint that proxies and caches the external web resources the pages load (CDN scripts, fonts, CSS), from the hosts
 * it is given alone ({@code [server] webCache.hosts}, {@link #DEFAULT_HOSTS} by default).
 * <p>
 * Route: GET /web-cache/{*url} where url is the full original URL (without scheme prefix). A host outside the list,
 * and a path with a {@code .} or {@code ..} segment, are answered {@code 404}; a redirect is followed only to a listed
 * host, over https, at most {@value #MAX_REDIRECTS} times.
 * <p>
 * On first request the file is downloaded from the original source and stored under
 * {@code data/web-cache/<host>/<path>}. Subsequent requests are served directly from disk.
 */
public class WebCacheController {

    /** The hosts the Store's pages load from: the CDN of their scripts, Google's fonts and their files, jspm. */
    public static final List<String> DEFAULT_HOSTS = List.of("cdn.jsdelivr.net", "fonts.googleapis.com",
            "fonts.gstatic.com", "jspm.dev");

    /** The redirects a download follows, each to a listed host. */
    static final int MAX_REDIRECTS = 5;

    /** What a download asks of the network: one request, with no redirect followed. */
    @FunctionalInterface
    interface Fetcher {

        Fetched fetch(URI uri) throws IOException, InterruptedException;
    }

    /** One answer: its status, the {@code Location} of a redirect ({@code null} for none), and its body. */
    record Fetched(int status, String location, InputStream body) {
    }

    private static final Log LOG = Log.getLogger(WebCacheController.class);

    private static final Map<String, String> CONTENT_TYPES = Map.ofEntries(
            Map.entry(".js", "application/javascript; charset=utf-8"),
            Map.entry(".mjs", "application/javascript; charset=utf-8"),
            Map.entry(".css", "text/css; charset=utf-8"),
            Map.entry(".html", "text/html; charset=utf-8"),
            Map.entry(".json", "application/json; charset=utf-8"),
            Map.entry(".woff", "font/woff"),
            Map.entry(".woff2", "font/woff2"),
            Map.entry(".ttf", "font/ttf"),
            Map.entry(".otf", "font/otf"),
            Map.entry(".eot", "application/vnd.ms-fontobject"),
            Map.entry(".svg", "image/svg+xml"),
            Map.entry(".png", "image/png"),
            Map.entry(".jpg", "image/jpeg"),
            Map.entry(".gif", "image/gif"),
            Map.entry(".ico", "image/x-icon"),
            Map.entry(".map", "application/json"));

    private final Path cacheDir;
    private final Set<String> hosts;
    private final Fetcher fetcher;

    WebCacheController(Path cacheDir, Collection<String> hosts, Fetcher fetcher) {
        this.cacheDir = cacheDir;
        this.hosts = hosts.stream()
                .map(host -> host.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        this.fetcher = fetcher;
    }

    /** The cache under {@code data/web-cache}, for {@code hosts} (empty: {@link #DEFAULT_HOSTS}). */
    public static void configure(JavalinConfig config, List<String> hosts) {
        configure(config, new WebCacheController(StoreConfig.getDataDir()
                .resolve("web-cache"), hosts.isEmpty() ? DEFAULT_HOSTS : hosts, httpFetcher()));
    }

    static void configure(JavalinConfig config, WebCacheController controller) {
        // Use a before handler to intercept all /web-cache/ paths (multi-segment)
        config.routes.before(ctx -> {
            if (ctx.path().startsWith("/web-cache/")) {
                controller.handle(ctx);
                ctx.skipRemainingHandlers();
            }
        });
    }

    protected void handle(Context ctx) {
        // Extract everything after "/web-cache/"
        String encodedUrl = ctx.path().substring("/web-cache/".length());
        if (encodedUrl.isEmpty()) {
            ctx.status(400).result("Missing URL");
            return;
        }

        // Extract host from URL path (first segment): one of the list, and a path with no dot segment
        int firstSlash = encodedUrl.indexOf('/');
        String host = (firstSlash > 0 ? encodedUrl.substring(0, firstSlash) : encodedUrl).toLowerCase(Locale.ROOT);
        if (!hosts.contains(host) || hasDotSegment(encodedUrl)) {
            ctx.status(404).result("Not found");
            return;
        }

        String queryString = ctx.queryString();
        String sourceUrl = "https://" + encodedUrl + (queryString != null ? "?" + queryString : "");

        // Derive local cache path from URL (host + path + query hash)
        Path localPath = resolveCachePath(encodedUrl, queryString);

        try {
            if (!Files.exists(localPath)) {
                downloadAndCache(sourceUrl, localPath);
            }

            String contentType = guessContentType(localPath.getFileName().toString());
            ctx.contentType(contentType);

            // For CSS and JS module files, rewrite URLs so sub-resources also go through cache
            if (contentType.startsWith("text/css") || contentType.startsWith("application/javascript")) {
                ctx.header("Cache-Control", "public, max-age=86400");
                String content = Files.readString(localPath);
                // Rewrite full URLs: https://host/path → /web-cache/host/path
                content = content.replace("https://", "/web-cache/");
                // Rewrite absolute path imports from the same host: "/path" → "/web-cache/host/path"
                // Handles jspm.dev pattern: import "/npm:..." → import "/web-cache/jspm.dev/npm:..."
                content = rewriteAbsoluteImports(content, host);
                ctx.result(content);
            } else {
                ctx.header("Cache-Control", "public, max-age=31536000, immutable");
                ctx.result(Files.newInputStream(localPath));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.error("Web cache interrupted for: {}", sourceUrl, e);
            ctx.status(502).result("Failed to fetch resource");
        } catch (Exception e) {
            LOG.error("Web cache error for: {}", sourceUrl, e);
            ctx.status(502).result("Failed to fetch resource");
        }
    }

    private void downloadAndCache(String sourceUrl, Path localPath) throws IOException, InterruptedException {
        LOG.info("Downloading and caching: {}", sourceUrl);

        var uri = URI.create(sourceUrl);
        for (int redirects = 0;; redirects++) {
            var fetched = fetcher.fetch(uri);
            try (InputStream body = fetched.body()) {
                if (fetched.status() >= 300 && fetched.status() < 400 && fetched.location() != null) {
                    if (redirects == MAX_REDIRECTS) {
                        throw new IOException("Too many redirects fetching " + sourceUrl);
                    }
                    uri = uri.resolve(fetched.location());
                    if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                            || !hosts.contains(uri.getHost()
                                    .toLowerCase(Locale.ROOT))) {
                        throw new IOException("A redirect off the cached hosts, fetching " + sourceUrl + ": " + uri);
                    }
                    continue;
                }
                if (fetched.status() < 200 || fetched.status() >= 300) {
                    throw new IOException("HTTP " + fetched.status() + " fetching " + sourceUrl);
                }
                Files.createDirectories(localPath.getParent());
                Files.copy(body, localPath, StandardCopyOption.REPLACE_EXISTING);
                return;
            }
        }
    }

    /** Fetches over the network, one request at a time, following no redirect. */
    static Fetcher httpFetcher() {
        var client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(15))
                .build();
        return uri -> {
            var request = HttpRequest.newBuilder()
                    .uri(uri)
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "Mozilla/5.0 (compatible; WDC-WebCache/1.0)")
                    .GET()
                    .build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            return new Fetched(response.statusCode(), response.headers()
                    .firstValue("Location")
                    .orElse(null), response.body());
        };
    }

    /** Whether a segment of the path is {@code .} or {@code ..}, plain or percent-encoded. */
    static boolean hasDotSegment(String path) {
        for (var segment : path.split("/", -1)) {
            var decoded = segment.replace("%2e", ".")
                    .replace("%2E", ".");
            if (decoded.equals(".") || decoded.equals("..")) {
                return true;
            }
        }
        return false;
    }

    private Path resolveCachePath(String urlPath, String queryString) {
        // Sanitize the characters a file name may not hold (a dot segment was refused before)
        String sanitized = urlPath.replaceAll("[<>:\"|?*]", "_");
        Path path = cacheDir.resolve(sanitized);

        // If the path has no recognized file extension, it's a bare package import (e.g., npm:lit@2, base@0.40)
        // Store as _index.js inside a directory to avoid file/directory conflicts
        String fileName = path.getFileName().toString();
        if (!hasFileExtension(fileName)) {
            path = path.resolve("_index.js");
        }

        // If there's a query string, encode it into the filename
        if (queryString != null && !queryString.isEmpty()) {
            fileName = path.getFileName().toString();
            String queryHash = Integer.toHexString(queryString.hashCode());
            int dotIdx = fileName.lastIndexOf('.');
            if (dotIdx > 0) {
                fileName = fileName.substring(0, dotIdx) + "_" + queryHash + fileName.substring(dotIdx);
            } else {
                fileName = fileName + "_" + queryHash;
            }
            path = path.getParent().resolve(fileName);
        }

        // Ensure the resolved path stays within cacheDir (path traversal protection)
        if (!path.normalize().startsWith(cacheDir.normalize())) {
            throw new SecurityException("Path traversal attempt detected");
        }

        return path;
    }

    private static String guessContentType(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot > 0) {
            String ext = filename.substring(dot).toLowerCase();
            // Handle hashed filenames (e.g., "elements_abc123.js")
            String mapped = CONTENT_TYPES.get(ext);
            if (mapped != null) {
                return mapped;
            }
        }
        return "application/octet-stream";
    }

    /**
     * Checks if a filename ends with a recognized file extension (not just any dot like version numbers).
     */
    private static boolean hasFileExtension(String fileName) {
        int lastDot = fileName.lastIndexOf('.');
        if (lastDot <= 0) {
            return false;
        }
        String ext = fileName.substring(lastDot).toLowerCase();
        // Known web resource extensions
        return CONTENT_TYPES.containsKey(ext);
    }

    /**
     * Rewrites absolute path imports for JS modules from jspm.dev.
     * <p>
     * jspm.dev uses: import "/npm:@spectrum..." → import "/web-cache/jspm.dev/npm:@spectrum..."
     * Only rewrites paths starting with /npm: to avoid breaking other JS code.
     */
    private static String rewriteAbsoluteImports(String content, String host) {
        if (!host.equals("jspm.dev")) {
            return content;
        }
        String prefix = "/web-cache/" + host;
        // Only rewrite "/npm: and '/npm: patterns (jspm.dev module imports)
        content = content.replace("\"/npm:", "\"" + prefix + "/npm:");
        content = content.replace("'/npm:", "'" + prefix + "/npm:");
        return content;
    }
}
