# 0165. The configuration is versioned, and the secrets are local

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0154](0154-the-backend-turns-nothing-open-by-default.md) and [0069](0069-what-the-platform-shapes-and-what-is-kept-on-purpose.md)

## Context

ADR 0154 kept `work/config/application.toml` out of git, because it was where a secret went, and versioned `application.example.toml` as the model `work/bin/start-server.sh` copied on the first start. An `application.local.toml` beside it is read over it, and git ignores it: the secrets have a file of their own, so `application.toml` no longer has to hold any. A copy made once from the example also kept what the example had then, and drifted from it.

## Decision

- **`work/config/application.toml` is versioned.** It holds the configuration the repository runs with and nothing that must stay out of git: no password, no `security.jwt.secret`, no token, no path of one machine. It turns no development setting on, as 0154 decided.
- **`work/config/application.local.toml` holds the secrets,** what belongs to one machine, and the development settings (`server.devMode`, `server.cors.allowAll`, `server.sessionTtlSeconds = 0`). It is read over `application.toml`, its keys win, and git ignores it.
- **`work/config/application.example.toml` stays versioned as the reference.** It lists every key with its default and explains it; no host reads it.
- `work/bin/start-server.sh` copies nothing. The backend still does not start without `application.toml`, and every key left out takes its default.

## Consequences

- A fresh clone starts with no copy step. The secret is kept in `config/jwt.secret` on the first start (`JwtSecretFile`), and the instances of a mesh set the same `security.jwt.secret` in their `application.local.toml`.
- A change to `application.toml` reaches everyone who pulls it. A secret put there by mistake would go into git, so the file's header says where secrets go.
- A copy of `application.toml` made before becomes the versioned one; what it turned on for the development (development mode, CORS for every origin, a session TTL of 0) moves to `application.local.toml`.
- The compose setup is unchanged: its `entrypoint.sh` writes the container's own `application.toml` from the environment, and that file never goes into the image. Vaadin and SWT keep the `work/` of their modules.
