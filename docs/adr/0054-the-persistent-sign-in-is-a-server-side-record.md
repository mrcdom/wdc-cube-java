# 0054. The persistent sign-in is a server-side record

- **Date:** 2026-12-21
- **Status:** Accepted; amends [0035](0035-a-remote-view-follows-its-user.md) (how the persistent token is ended when its user changes)

## Context

A remote host keeps its user signed in across visits with a persistent token ("remember me", 30 days), which starts a new session (`SessionResume`). It was a JWT signed with the server's secret that carried the user and the user's stamp (claim `stp`), a digest of the login, roles and password verifier: a new password, roles or login made the token worthless.

That design had three faults:

- **The stamp could be tested offline.** It was a digest of the user's data without a key. Anyone holding a token (a copied storage, a log) could compute stamps for candidate passwords until one matched, with no server involved.
- **It could not be revoked.** Signing out removed the token from the client only; a copy stayed valid for its 30 days while the user stayed as they were.
- **Its stamp could be older than the user.** It was computed from the user read at the start of a sign-in; a change in between could leave a token stamped for the user as they were before.

## Decision

**The persistent token is a random value, and the server keeps its record.** A sign-in asked to be persistent (`AuthenticationService.login(..., persistent)`) answers 32 random bytes (Base64url). The server stores only their SHA-256 digest, with the user, the user's stamp and the expiry, in `EN_PERSISTENT_LOGIN`. The token carries nothing; the stamp never leaves the server.

**The stamp comes from the user the sign-in verified.** The token is made after the sign-in reads the user again and finds them unchanged, from that row.

**A resume finds the record by the digest.** It is refused, and the record forgotten, when the record expired, its user no longer exists, or the user's stamp is no longer the one recorded.

**Records end with what ends the access they give.** Signing out removes the record of the token it is given (`SignOut` takes both tokens); ending a user's sessions (`endSessionsOf`) removes all of that user's records; the expired ones are removed with the expired sessions.

## Consequences

- A token or a database row reveals nothing that can be tested against a password: the token is random, and a digest of 256 random bits cannot be inverted.
- Signing out on a device ends its persistent sign-in everywhere, on every instance (the record is in the database).
- A resume reads one row by primary key, besides the user.
- `SignOut`'s body is an object with the refresh and the persistent token; `AuthenticationService.createPersistentToken` is gone.

## Alternatives considered

- **Key the stamp with the server's secret (an HMAC) and keep the JWT:** ends the offline test, but not the lack of revocation.
- **A list of revoked tokens:** revokes, but grows with every sign-out for 30 days and still carries the stamp to the client.
