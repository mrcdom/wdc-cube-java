# 0105. Sign-in and sessions are modules of the framework

- **Date:** 2026-12-26
- **Status:** Accepted; amended by [0138](0138-a-session-the-server-lost-is-seen-by-the-runner-of-the-actions.md)

## Context

An application that signs its users in needs the same pieces the Store has:

- the six session actions;
- the client session that signs in with SCRAM, renews its token once and resumes with a persistent token;
- the service that checks the proof, keeps the sessions in the database and tells the other instances about them;
- the wait after failed sign-ins, and the limit per client address;
- the four tables;
- on the presentation side, the cycle of a session: started, resumed, undone, ended, lost.

All of this lived in the Store's modules, bound to its user repository, its generated jOOQ classes and its configuration. A second application would have to copy it, and its copy would drift from the Store's.

## Decision

**Sign-in and sessions are three pieces of the framework. The application gives its users, the names of its tables and its limits, and adds what is its own in hooks.**

1. **`framework-api`, package `api.session`: the contract and the client session.**
   - The six actions: `SignInChallenge`, `SignIn`, `SessionResume`, `SessionRenew`, `SignOut` and `SessionQuery`. Their routes are fixed, under `/auth` and `/session`, as is their error subject, `session`. `SessionApi.ALL` lists them.
   - `SessionStructs`.
   - `UserSession`: the client session, the Store's `StoreSession` until now. It compiles to TeaVM, like the rest of the module.
2. **`framework-auth`, server only: the service, the stores, the action implementations and the table migration.**
   - `AuthUsers` is the one thing the application implements: `byLogin(login)`, matched by `LoginKey`, and `byId(id)`. Each answers an `AuthUser`: id, login, name, verifier, roles and stamp. `AuthUsers.stamp(parts...)` makes the stamp.
   - `AuthSettings` holds the users, the JWT secret and the module's `DSLContext`, and optionally:
     - the table names (`AuthTables`);
     - how long a refresh token renews;
     - the notices between instances (`SessionEvents`);
     - the meters (`AuthMeters`);
     - the wait policy (`LoginThrottle.Policy`).
   - The host installs `new AuthenticationServiceImpl(settings)` in `AuthenticationService.BEAN`. It registers the actions with `SessionApiImpls.register(registry, signInsPerMinute)`; they read the users from that service.
   - The tables are reached by name through jOOQ, with no generated code.
   - `AuthTables.migration(dsl)` creates the tables. A prefix names them (`EN_` unless set; never empty, and another one is a migration of its own, [0138](0138-a-session-the-server-lost-is-seen-by-the-runner-of-the-actions.md)), and the users table and its id column are the target of the foreign keys. A step creates only what is missing, so on a database that already has the tables it is only recorded.
   - The framework takes no metrics library: `AuthMeters` is the hook the host counts with.
3. **`framework-cube-session`: the cycle of a session, on top of the cube.**
   - `SessionApplication extends CubeApplication` holds the `UserSession` and the user signed in (`user()`).
   - It keeps the persistent token in the client's secure persistent storage, under a key the application names.
   - It runs the cycle: `startSession`, `resumeSession` (once per run), `undoSignIn`, `endSession` and `sessionLost`. `endedTheSession(caught)` turns a refusal with `SESSION_EXPIRED` into a lost session.
   - Hooks: `sessionStarted(user)`, `sessionEnded(how)` and `userRenewed(user)`.
   - `framework-cube` still does not depend on the API.

**The session's answer carries only what is the framework's: id, name and roles.** What the application keeps about its user beyond that (a unit, a display color) it reads with an action of its own, in `sessionStarted`. The framework's contracts stay fixed and typed, with nothing opaque on the wire.

The Store runs on the three pieces:

- `StoreAuthUsers` reads `EN_USER`;
- `StoreSecurityMeters` keeps its Micrometer counters;
- `DBCreate` lists `AuthTables.DEFAULT.migration(dsl)` first;
- `StoreApplication` makes its `Subject`, clears the cart and goes to the login in the hooks.

The routes, the answers and `docs/openapi.json` do not change.

## Consequences

- An application signs its users in by implementing `AuthUsers`, listing the migration, installing the service and registering the actions. Its presentation extends `SessionApplication`.
- `framework-auth` joins the modules the client side may not take (the Store's `no-server-code` rule).
- The Store keeps its generated jOOQ classes of the four tables. Its old migrations and its tests use them, and its schema still has the tables.
- The made-up salts of unknown users stay derived as before, so existing answers do not change.

## Alternatives considered

- **The cycle inside `framework-cube`.** One module fewer, but every cube application would carry the API, sessions or not.
- **The application's data in the session's answer.** One request fewer after a sign-in, but the framework's contracts would carry an untyped value, and each application would register a codec for it.
- **Tables without foreign keys.** The framework would not need to know the users table, but a session could refer to a user that does not exist.
