# 0082. One secret signs everything, and the API refuses what it cannot keep

- **Date:** 2026-12-24
- **Status:** Accepted (amends [0023](0023-remote-channel-key-per-connection.md))

## Context

A review of 2026-12-24 of the API and its security found:

- **Two secrets for one deployment.** The JWT secret signed the tokens and gave the mesh its key, and a second one, `[remote] signingKey`, generated on the first start and written to the local configuration, signed the remote view's session ids. A deployment had to keep two secrets equal on every instance, and changing one left the other in force.
- **The `Bearer` scheme was read only as written so**, though the scheme of an `Authorization` header is case-insensitive (RFC 9110 §11.1).
- **A price change read the product, then wrote it**: two statements where one says whether the row exists.
- **A renewal that could not tell the other instances failed**, though its token was spent and the new one stored.
- **A failure without a JSON body** (a proxy's 429 or 503) was read as `api.INTERNAL`, whatever its status.
- **The user's stamp was part of the service's contract** (`AuthenticationService.userStamp`), though only the server's own sign-in reads it.
- **A blank login reached the sign-in** from a caller in the process, where no codec refuses it.
- **The refresh token lived 7 days, fixed.**
- **The example secret** in the configuration was a placeholder long enough to pass the minimum, and the refused example was compared without trimming.
- **A login could be stored longer than a sign-in keeps it** (255 characters in `EN_USER`, 100 in the challenge's key), so it never signed in.
- **The sign-in actions had no description** in the OpenAPI document.
- **An invalid CORS wildcard was ignored without a word** (`http://*.x`, or one with a port).
- **No test showed that the backend, whose last handler answers every failure with a 500, still answers 413** to a request too large.

## Decision

- **The remote signing key derives from the JWT secret:** HMAC-SHA256 of the label `wdc-store/remote-session-ids/v1` under the secret (`RemoteSigningKey.from`). `[remote] signingKey`, the key written to the local configuration and the compose variable are gone. One secret protects tokens, mesh and remote sessions, and changing it ends all three together. The framework still takes any key (`RemoteAppSecurity.withKey`); where it comes from is the application's choice.
- **`Bearer` is read in any case.**
- **A price change is one `update`**, and no row changed is `product.NOT_FOUND`.
- **A notice to the other instances that fails is a notice missed:** it is logged, and the renewal or the end stands.
- **A failure without a JSON body is the `Api.Error` of its status** (429 with the seconds of `Retry-After`, 503, …), with the body's text, at most 200 characters, or the error's own; a status without one is `api.INTERNAL`, a gateway's 502 and 504 `api.UNAVAILABLE`.
- **The stamp is read in the user repository** (`UserRepositoryImpl.sessionStampOf`); the service's contract no longer has it.
- **The sign-in implementations refuse a blank login, proof or nonce** as `api.INVALID_INPUT`, as the codecs do on the wire.
- **The refresh token's life is a setting:** `[security] refresh.token.ttl.days`, 7 by default, at least 1.
- **The configuration shows `a-long-random-secret`**, and that text is refused after trimming, like the example once carried.
- **A login is at most 100 characters, its key too** (`UserRepositoryImpl.MAX_LOGIN_LENGTH`), refused where it would be written.
- **The five `/auth/*` actions describe themselves** in the OpenAPI document.
- **A CORS wildcard is for https at its default port**, written `*.example.org` or `https://*.example.org`; any other stops the start, saying why.
- **A test starts the whole backend** and sends it a request too large: 413.

## Consequences

- A deployment keeps one secret per instance group; the compose setup and CI generate one fewer.
- Changing `security.jwt.secret` also invalidates the remote view's session ids: open tabs reload into new sessions.
- A configuration with an invalid wildcard no longer starts until it is fixed.
- A login of more than 100 characters, accepted before by the table, is refused.

## Alternatives considered

- **Keeping a separate remote key:** it guards nothing the JWT secret does not, and doubled what an operator must keep equal everywhere.
- **Hashing a long login in every table that keeps it:** it hides the limit instead of stating it; one rule for every table is simpler.
