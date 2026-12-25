# 0059. A session holds no key pair, and the backend makes its JWT secret when none is configured

- **Date:** 2026-12-22
- **Status:** Accepted; amends [0029](0029-sessions-in-the-database-and-a-mesh-between-instances.md) (a session's row holds no key)

## Context

Each session was made with an RSA-2048 key pair, at its sign-in and again at each renewal, and kept in `EN_USER_SESSION`: the public key, and the private key encrypted with AES-256-GCM under a key derived from `security.jwt.secret`. The key once deciphered a password a client sent to the user API; that API is gone, and nothing reads the pair any more. It still cost a key generation per sign-in and per renewal, two columns and an encryption per row, and a decryption per session read from the database.

The JWT secret has no default: the backend does not start without one. In development, `work/bin/start-server.sh` wrote a random one into `config/application.local.toml` when none was set; a backend started any other way (from the IDE, with `mvn exec:java`, from its JAR) did not start at all.

## Decision

**A session holds no key pair.** A session is its id, its user, the user's login and roles, the refresh token and when its access token expires. `EN_USER_SESSION` has no `PUBLIC_KEY` nor `PRIVATE_KEY`; a database from before has them dropped at the start (`DBCreate`), and its sessions go on. `SecurityContext` carries the user's id, login and roles, and no key.

**The backend makes its JWT secret when none is configured.** A configured `security.jwt.secret` — in `application.toml`, `application.local.toml`, or what the container's entrypoint writes from `STORE_JWT_SECRET` — is the one used, and a weak one still stops the start. With none, the backend generates 32 random bytes (`SecureRandom`, in hex), writes them into `config/application.local.toml`, which git ignores, logs a warning saying so, and reads them there on the next starts (`JwtSecretSupport`). With `cluster.peers` and no secret it does not start: the instances of a mesh must all have the same one. The start script writes no secret.

## Consequences

- A sign-in and a renewal make no key; a session read from the database needs no decryption.
- During a rolling upgrade, an instance from before cannot write sessions once a new one has dropped the columns: upgrade the instances together.
- Every way of starting the backend starts it the same; the secret it generated lasts as long as the work directory's local configuration.

## Alternatives considered

- **Keep the pair for a future use:** a key nothing reads protects nothing, and costs on every sign-in.
- **Leave the generation to the start script:** only one way of starting the backend had it.
- **A secret made at each start, kept nowhere:** every restart would end every session.
