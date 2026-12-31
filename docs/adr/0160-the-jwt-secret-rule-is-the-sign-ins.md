# 0160. The JWT secret's rule is the sign-in's, in the framework

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0154](0154-the-backend-turns-nothing-open-by-default.md)

## Context

ADR 0154 made a rule for `security.jwt.secret`: at least 32 bytes, and none of the public texts this repository's configurations show. It put `JwtSecretRule` in the Store's `persistence.impl`, where the Store's three hosts make their sign-in. Another application got none of it. The pet shop wrote its own copy, which checks the length but not the public texts.

## Decision

- **`JwtSecretRule` is in `framework-auth`**, beside the sign-in it protects.
- **`AuthSettings` applies it.** Its constructor refuses a secret that breaks the rule (`IllegalStateException`, saying how to make one), so every application that makes a sign-in gets the rule without calling it.
- **The public texts the framework refuses are the examples its own repository's configurations show.** An application whose configurations show other examples refuses them too, with `JwtSecretRule.require(secret, alsoPublic...)`, before it makes the settings.
- **A host that derives other keys from the secret** (the Store's backend, for its mesh) may call `JwtSecretRule.require` itself, before it derives them; the settings check again.

## Consequences

- The Store no longer has a copy of the rule; its hosts and its tests use the framework's.
- An application cannot sign in with a short secret or with an example it copied. Its tests use a secret of 32 bytes or more.
