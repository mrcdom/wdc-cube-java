# 0161. The work directory is the framework's

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0025](0025-explicit-work-directory.md)

## Context

ADR 0025 gave every host an explicit work directory with fixed folders: `config/`, `data/`, `log/`, `tmp/` and `deployment/`. The Store wrote it in `StoreConfig`, and the secret a backend keeps when none is configured in its backend's `JwtSecretSupport`. Another application wrote the same again: the pet shop's `PetshopConfig.Internals` builds the folders by hand, under other names.

## Decision

- **`WorkDir` is in `framework-domain`**, beside `AppConfig`.
  - `WorkDir.of(args, env, envName)` reads `--workdir=<folder>`, or the variable the application names, and refuses none and a folder that does not exist.
  - `withoutArg(args)` gives back what the host reads itself.
  - `dir()`, `configDir()`, `dataDir()`, `logDir()`, `tmpDir()` and `deploymentDir()` name the fixed folders.
  - `load()` reads `config/application.toml` with `application.local.toml` over it, and makes `data/`, `log/` and `tmp/` when they are missing.
- **`JwtSecretFile` is in `framework-auth`**, beside the secret's rule (ADR 0160). `ensure(config)` gives the configured `security.jwt.secret`, or, when there is none, the work directory's own, generated on the first start and kept in `config/jwt.secret` (ADR 0065).
- **The Store keeps `StoreConfig`** for its settings and its static access to the folders, made over a `WorkDir`. Its API does not change.

## Consequences

- An application gets the work directory, its folders and the kept secret from the framework, under the same names as the Store.
- The pet shop drops its own folders when it takes the framework's.
