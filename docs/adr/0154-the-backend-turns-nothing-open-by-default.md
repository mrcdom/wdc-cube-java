# 0154. The backend turns nothing open by default

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0069](0069-what-the-platform-shapes-and-what-is-kept-on-purpose.md); amended by [0160](0160-the-jwt-secret-rule-is-the-sign-ins.md) and [0165](0165-the-configuration-is-versioned-and-the-secrets-are-local.md)

## Context

- **The web cache fetched from any host.** `/web-cache/<host>/<path>` asked `https://<host>/<path>` for whatever host the address named, followed every redirect, and kept the answer on disk, with no session. Any client could make the backend fetch an address inside its own network.
- **The versioned configuration turned development on.** `work/config/application.toml` was in git with `devMode = true` and `cors.allowAll = true`. A backend started from it served `POST /__dev/db-reset`, which empties and seeds the database, to anyone who could reach it.
- **The domain held the server's rule for the JWT secret.** `StoreConfig.requireJwtSecret` sat in the domain module, which the clients compile, although only the hosts that sign tokens apply it.
- **A folder's name said less than what it holds.** The work directory's `frontend` holds everything the backend deploys, the API's page among them, not only the Store's clients; its temporary folder was `temp`, where `tmp` is the usual name.

## Decision

- **The web cache fetches only from its hosts.** It takes `[server] webCache.hosts`. The default is the hosts the Store's pages load from: `cdn.jsdelivr.net`, `fonts.googleapis.com`, `fonts.gstatic.com` and `jspm.dev`. Any other host is `404`, and so is a path with a `.` or `..` segment, plain or percent-encoded; neither fetches anything. A redirect is followed by the cache itself, only to a listed host over https, at most 5 times. The cache stays in both modes, since the pages load their scripts through it.
- **The versioned configuration is an example.** `work/config/application.example.toml` is in git, holds no secret and turns no development setting on. `work/config/application.toml` is ignored. `work/bin/start-server.sh` makes it from the example when it is missing, and says so. `application.local.toml` still goes on top. Development mode, CORS for every origin and a session TTL of 0 are each a line of one's own copy.
- **The rule of the JWT secret is the server's.** `JwtSecretRule`: at least 32 bytes, and none of the texts this repository's configurations show. Every host that makes its sign-in gets it: the backend, Vaadin and SWT. It is in `framework-auth`, applied by `AuthSettings` (ADR 0160).
- **The folders are `tmp` and `deployment`.** `StoreConfig.getTmpDir()` and `getDeploymentDir()` give them. The web clients build into `work/deployment/<name>`.

## Consequences

- `WebCacheControllerTest` holds the cache's rules over a fake network: a host off the list, a dot segment, a redirect on and off the list, and a loop of redirects.
- A copy of `work/config/application.toml` made before keeps what it had. A new one has development mode off, so the watch scripts' live reload needs `devMode = true` in it.
- A work directory made before keeps its `temp` and `frontend` folders until they are renamed. The hosts create `tmp`, and serve the web clients from `deployment`.
