# 0086. The API keeps apart what it is told apart

- **Date:** 2026-12-24
- **Status:** Accepted

## Context

A review of 2026-12-24 of the API found:

- **The key of a kept answer took two requests for one.** It joined the query's names and values as they were decoded, so `?a=1%26b=2` and `?a=1&b=2` were the same call, and a write sent under the same `X-Request-Id` to the second got the first one's answer.
- **A renewal or a resume with a blank token** was refused by the wire's codec, but a caller in the process, where no codec reads the action, reached the service with it.
- **An allowed origin of the CORS that was no origin** (a path, a user, a space) was kept, and never matched what a browser sends: the start said nothing, and the origin was refused in silence.
- **The configuration's comment** said the generated secret was written to `application.local.toml`; it is kept in `config/jwt.secret`.

## Decision

- **The call a kept answer is found by writes each name and value encoded** (`URLEncoder`, UTF-8), so a separator inside a value is never taken for one.
- **`SessionRenew` and `SessionResume` refuse a missing or blank token** with `Codecs.required`, as `SignIn` does: `api.INVALID_INPUT`, the same in the process and over REST.
- **An entry of `server.cors.allowedHosts` without `*` must be an origin**, `scheme://host[:port]` or a host for https, with no path, query, fragment or user; any other stops the start, saying which entry and why, as an invalid wildcard does.
- The configuration's comment says where the secret is kept.

## Consequences

- `IdempotentWritesRestTest.anEncodedSeparator_isNotTheSeparator`, `BlankSignInTest.aBlankToken_isAnInvalidInput` and `CorsTest.anEntryThatIsNoOrigin_isRefusedAtTheStart` check them.
