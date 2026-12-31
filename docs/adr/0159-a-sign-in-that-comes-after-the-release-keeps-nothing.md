# 0159. A sign-in that comes after the release keeps nothing, and ends its persistent sign-in

- **Date:** 2026-12-31
- **Status:** Accepted

## Context

A sign-in runs off the turn of the actions: the server answers it, and then the login presenter calls `SessionApplication.startSession(user, persistentToken)`. The application can be released in between, when its page closes or its remote session expires, or from the `sessionStarted` hook itself. The release closes the `UserSession` and ends the API session on the server. It leaves the persistent sign-in, because the client that keeps its token signs in with it again.

But a sign-in released this way made a new persistent sign-in whose token no client keeps: `startSession` had not stored it yet, or stored it in a client that is gone. The server kept it valid until it expired, a credential no one could use or end.

## Decision

- **`startSession` checks whether the application ended, before and after the hook.**
  - Ended before: it keeps neither the user nor the token, tells the application nothing (it has no presenters left to hear it), and ends the new persistent sign-in on the server.
  - Ended during `sessionStarted`: it forgets the user, removes the token it stored, tells the application `sessionEnded(SessionEnd.UNDONE)`, and ends the persistent sign-in on the server.
- **`UserSession.endPersistentSignIn(token)` ends one on the server whether the session is closed or not.** It is a sign-out with only the persistent token. A server that cannot be reached leaves it to expire.
- **A resume makes no persistent sign-in** (`startSession(user, null)`), so it ends none: the client keeps the token it resumed with, as after any release.

## Consequences

- A persistent sign-in is valid only while a client keeps its token.
- An application released while its session starts still undoes what its hook began.
