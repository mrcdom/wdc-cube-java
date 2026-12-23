# 0065. The API refuses what it documents, and the backend keeps its secret in a file of its own

- **Date:** 2026-12-23
- **Status:** Accepted (the image action: superseded by [0072](0072-the-product-images-come-from-the-image-route-not-an-action.md))

## Context

A comparison with the same framework on another platform found points where the API said one thing and did another, or did less than it could:

- a parameter's bounds (`atLeast`, `atMost`) were written in the OpenAPI document and never checked: a `limit` out of range was cut to it, quietly;
- a public action got the user of whatever token came with the request;
- every sign-in action shared one count of calls per address, in a static field, whatever registry it ran in;
- with `server.cors.allowAll` the server reflected any origin with `Access-Control-Allow-Credentials: true`, so a page of any site could act as the user;
- the products' image route answered its failures with a status and no body, and any failure, the database out of reach included, as 500; the route was not in the document;
- a 405 did not say which methods the path has;
- the generated JWT secret was a line added to `application.local.toml`, rewritten by text; two starts at once could each keep a secret of their own;
- the login's key (`EN_USER.USERNAME_KEY`) had the login's width, though lower case can make a text longer.

## Decision

- **A parameter's bounds are refused when the request is read**, with `api.INVALID_INPUT`, and only a number takes bounds. The Store's `limit` (1 to 1000), `page` (from 0) and `pageSize` (1 to 1000) declare theirs; `StoreApi.MAX_ROWS` is the cap the server's reads have. An implementation called in the process checks the same itself.
- **A public action has no user**, whatever token comes with it: the dispatcher does not read the token, and the invoker gives the implementation none.
- **Each registry counts the sign-ins per address on its own** (`AddressRateLimit.forSignIns()`, given to each sign-in implementation).
- **`allowAll` lets any origin read the answers (`*`) without credentials**; the two together stop the start. The answers expose `Server-Timing` to the pages allowed.
- **The image route's failures have a code**, in an `ApiErrorBody`: 400 `api.INVALID_INPUT`, 404 `api.NOT_FOUND`, 503 `api.UNAVAILABLE` when the database is out of reach, 500 `api.INTERNAL` otherwise. The document describes the route, with its own server (the root, next to `/api`).
- **A 405 sends `Allow`**, the methods the path has.
- **The generated JWT secret is `config/jwt.secret`**: 48 random bytes in Base64, written to a temporary file, forced to disk and linked into place, readable by its owner only. The file appears whole and only once: two starts at once keep the same one. A configured secret still wins.
- **The login's key is 510 wide**, twice the login's (`Migration0004LoginKeyWidth`).
- **The purchase's refusal says the limit**: "A purchase has 1 to 1000 lines, each with a product and a quantity of at least 1."
- **The login has no branch for `api.FORBIDDEN`**, which the sign-in does not declare; its code 6 stays unused.
- **The document describes the actions as their use**: each summary says what the action gives, and each tag what its subject holds.

## Consequences

- A client that sent a `limit` out of range gets 400 where it got a cut list.
- A backend started before keeps the secret its `application.local.toml` holds: a configured one wins. A new work directory gets `config/jwt.secret`, which git ignores.
- A configuration with `allowAll` and `allowCredentials = true` no longer starts; the committed one sets only `allowAll`.
- The `ProductImageQuery` action stays: the SWT and Vaadin views read the images through it, in the process or over HTTP.
