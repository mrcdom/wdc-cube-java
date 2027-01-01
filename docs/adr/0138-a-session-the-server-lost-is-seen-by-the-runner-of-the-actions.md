# 0138. A session the server lost is seen by the runner of the actions

- **Date:** 2026-12-30
- **Status:** Accepted; amends [0105](0105-sign-in-and-sessions-are-modules-of-the-framework.md)

## Context

A session the server no longer took was lost only when its refusal reached the application's `alertUnexpectedError`, which asked `endedTheSession(caught)`. A presenter that handled the `ApiException` itself (the login, any screen that shows its own failure) never got there, so the user stayed signed in on the client with a session the server had ended. Around the cycle, three more steps could leave a session open: the login started the session (`startSession`) outside the `try` that undoes a sign-in, so a failing `sessionStarted` kept the token and the server's session; the service opened the session and then read the user again, with nothing to end it if that read failed; and `undoSignIn` after the application's release still called `sessionEnded`, on an application with no presenters left to hear it. The auth tables' migration, finally, had one name whatever its prefix, so a second prefix in a database that had the first was only recorded; an empty prefix named its constraints and indexes as the default does.

## Decision

- **The runner the application hands out sees a lost session.** `SessionApplication.actions()` runs each action through the session's runner; an action that needs a session (not `markPublic()`), refused with `SESSION_EXPIRED`, loses the session (`sessionLost`, in a turn of the application's actions) before the refusal reaches the presenter, which gets it as before. `endedTheSession(caught)` stays, for `alertUnexpectedError` to show nothing else.
- **A sign-in is undone wherever it fails after the credentials.** The login starts the session inside the `try` that undoes the sign-in: a session that cannot start leaves no token kept and no session open on the server, and the login says so.
- **A session the service opened and could not finish is ended.** When reading the user again, making the token or the persistent sign-in fails after the session opened, the service ends it and rethrows the failure. The read stays after the session opens: it is what catches a change of the user committed meanwhile.
- **After the release, nothing is told the application.** `undoSignIn` on a released application only forgets the user; `sessionEnded` is not called, and what the client keeps stays.
- **A prefix of the auth tables is a migration of its own, and never empty.** The default keeps the name `AuthTables` (no database runs its steps again); another prefix is `AuthTables_<prefix>`. An empty prefix is refused.
- **A first failure counted by another attempt is read again with either exception**: the framework's `ConstraintViolationException` (with `DataGuardListener`) or jOOQ's `IntegrityConstraintViolationException` (a DSL without it).

## Consequences

- No presenter has to remember the lost session: the login, a screen that shows its own failure and the alert all see it the same.
- A refusal of a public action (the sign-in, the resume, the renewal) says nothing of the session, and loses nothing.
- Two applications may keep their auth tables in one database under two prefixes.
- `UserSessionTest` (`framework-api`) tests the client's side of the cycle on its own; `SessionOpenedThenFailedTest` and `LoginThrottleRaceTest` (`framework-auth`), the service's.

## Alternatives considered

- **Reading the user before opening the session**, with no read after: one read less, but a change of the user's roles committed between the read and the session would leave the session with the old roles.
- **Not taking `EN_` out of the constraints' names**, so an empty prefix names them apart: it renames what every database has.
