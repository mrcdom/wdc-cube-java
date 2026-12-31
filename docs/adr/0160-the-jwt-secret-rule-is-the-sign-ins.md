# 0160. The JWT secret's rule is the sign-in's, in the framework

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0154](0154-the-backend-turns-nothing-open-by-default.md)

## Context

ADR 0154 made a rule for `security.jwt.secret`: at least 32 bytes, and none of the public texts this repository's configurations show. It put `JwtSecretRule` in the Store's `persistence.impl`, where the Store's three hosts make their sign-in. Another application got none of it. The pet shop wrote its own copy, which checks the length but not the public texts.

## Decision

- **`JwtSecretRule` is in `framework-auth`**, beside the sign-in it protects.
- **`AuthSettings` applies it.** Its constructor refuses a secret that breaks the rule (`IllegalStateException`, saying how to make one), so every application that makes a sign-in gets the rule without calling it.
- **The public text the framework refuses is its own example configuration's** (`a-long-random-secret`), and no application's. An application whose configurations show, or once showed, other examples refuses them too, with `JwtSecretRule.require(secret, alsoPublic...)`, before it makes the settings: the Store's hosts refuse `StoreConfig.PUBLIC_JWT_SECRET`.
- **A host checks the secret before anything opens.** The Store's backend reads it (`BusinessContext.jwtSecretOf`) and applies the rule first, before the database and before the keys it derives from it (its mesh's): with a secret that is none, it stops without touching the database. The settings check again.

## Consequences

- The Store no longer has a copy of the rule; its hosts and its tests use the framework's (`JwtSecretRuleTest`, `JwtSecretFileTest`, and the backend's `BackendSecretTest`, which also checks that the example configuration shows a text the rule refuses).
- An application cannot sign in with a short secret or with an example it copied. Its tests use a secret of 32 bytes or more.
