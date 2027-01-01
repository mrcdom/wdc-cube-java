# 0166. CORS is the framework's, and an origin is compared by its parts

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0030](0030-compose-setup-with-two-instances.md) and [0090](0090-every-answer-varies-by-origin-and-the-api-says-what-it-sends.md)

## Context

The server's CORS (`Cors`, its settings in `BackendServer.CorsSettings`) was the Store's backend's, so another application on the framework copied it. Its allowed origins were compared as text: `https://store.example.com:443`, the same origin as `https://store.example.com`, matched no entry written without the port, and an entry written with it matched no browser, which leaves the default port out. A request from the server's own origin was taken out of the rules by a servlet filter (`SameOriginFilter`, ADR 0030), which hid its `Origin` from everything after it.

## Decision

- **`Cors` and `CorsSettings` are in `framework-api-server`** (`br.com.wdc.framework.api.server.javalin`), beside `JavalinApiRoutes`: `new Cors(settings).configure(config)`, `Cors.allows(origin, entries)` (for a remote view's socket) and `Cors.addVary(ctx, header)`. `CorsSettings(allowAll, allowedHosts, allowCredentials)` refuses at its making `allowAll` with credentials, a wildcard that is not for https or writes a port, and an entry that is no origin, saying why; the Store's backend reads it from `[server] cors.*` and names the section in a refusal.
- **An origin is compared by its parts**: the scheme and the host in lower case, and the port, the scheme's default filled in when none is written (`https://x:443` is `https://x`; a scheme of an application's own, `tauri://`, has none). A wildcard, `*.example.org` or `https://*.example.org`, stands for the subdomains of the domain on https at its default port.
- **The server's own origin is judged in `Cors`**, by the request's `Host`, as a proxy passes it: such a request gets no CORS headers and needs no entry. `SameOriginFilter` is gone, and the `Origin` of such a request is no longer hidden; the remote view's socket checks it against its own host itself (`UpgradePolicy`), as it did.
- What it answers is as before: an allowed origin gets the headers, another is served without them, every answer carries `Vary: Origin` unless the policy is `*`, and the preflight is answered 204 for any path.

## Consequences

- An application on the framework installs the same CORS, with no copy of its own.
- An allowed origin written with its default port, or a browser's request to one, now matches.
- One filter of the servlet chain less: nothing between the web server and the routes changes a request.
