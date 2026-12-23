# 0077. A renewal stores what it read, and every failure of the API has its body

- **Date:** 2026-12-23
- **Status:** Accepted

## Context

A comparison with the same framework on another platform found four places where the API and its security answered less than they should:

- **A renewal kept the session's id and stored only its new refresh token and expiry.** It reads the user's login and roles as they are now, but another instance that read the session from the database got the ones signed in with.
- **A sign-in challenge's nonce was a UUID** in a column of a UUID's width (36): 122 random bits in a form chosen for identity, not for secrecy.
- **A path or a method no action has, under `/api`, got the web server's own 404 or 405**, with no failure body, and an exception no one handled answered `{"error":"Internal server error"}`: a client could not read either as a failure of the API.
- **A refusal for too many requests whose body says no `seconds`** (a limit outside the action) reached the client with no wait, though it came with `Retry-After`.

## Decision

- **A renewal stores the login and the roles it read**, with the refresh token and the expiry, in the same conditional `UPDATE` of the session's row: one session id, whatever instance reads it.
- **A nonce is 24 bytes of a `SecureRandom`, in Base64 URL without padding** (32 characters). `EN_AUTH_NONCE.NONCE` is 64 wide, in the schema and by `Migration0005NonceWidth` for a database from before; the jOOQ classes are generated again.
- **Every failure under the API answers `ApiErrorBody`.** After the actions' routes, a route for each method under `/api/*` hands the request to the dispatcher, which refuses it with 404 `api.NOT_FOUND`, or 405 `api.METHOD_NOT_ALLOWED` with the methods the path has in `Allow`. An exception no one handled answers 500 `api.INTERNAL` with that body (`JavalinApiRoutes.answerFailure`), its text kept in the server's log.
- **The HTTP runner reads `Retry-After`.** A refusal `api.TOO_MANY_REQUESTS` whose body has no `seconds` takes them from the header; one whose body has them keeps its own.

## Consequences

- Tests: `SessionsAcrossInstancesTest` (a renewed session read from the database has the login and roles the renewal read; a nonce is 32 characters of Base64 URL), `SchemaMigrationTest` (the column is 64 after the migration), `ApiUnknownRouteRestTest` (404, 405 with `Allow`), `FailureBodyRestTest` (500) and `RetryAfterTest`.
- A nonce still in flight from before the change is a UUID, which the wider column holds; it expires within its minute as before.
