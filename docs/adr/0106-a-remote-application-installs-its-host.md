# 0106. A remote application installs its host

- **Date:** 2026-12-26
- **Status:** Accepted; amended by [0146](0146-a-hosting-hands-itself-to-the-applications-it-makes.md)

## Context

An application served to remote views extends the application's own class, as the Store's does: `StoreApplicationImpl extends StoreApplication`, which extends `SessionApplication`, which extends `CubeApplication`. Java allows one base class, so the remote side cannot be a class in that chain.

The Store's remote application therefore carried, by hand:

- eight overrides of `CubeApplication`'s client hooks, each only handing the call to its `RemoteApplicationSupport`: where loads run, the client's files, the deliveries settled, ciphered values, the two storages, the history and the client's address;
- the support's callbacks (`RemoteApplicationSupport.Host`);
- the making of a session (its life span, its first message, the release of a making that fails);
- the release once, and the session leaving the registry;
- the registry and its limits, read from configuration;
- the signing key, derived from the JWT secret;
- the list of frontends the host serves;
- a notice to every live session, off the caller's thread.

A second application would copy all of it.

## Decision

**The cube's client hooks are one object, `ClientHost`, that an application installs once. The remote side is a `RemoteApplicationSupport` installed as that host, and what every remote application shares is `RemoteHosting`.**

1. **`framework-cube`: `ClientHost`.**
   - It holds the hooks that depend on where the client is: `startOffTurn`, `requestClientFile`, `deliveriesSettled`, `decipherClientValue`, `sessionStore`, `persistentStore`, `updateHistory` and `clientAddress`.
   - `CubeApplication.useHost(host)` installs it, once, in the application's constructor; a second is refused. From then on each hook goes to it. Without one, each hook keeps its default, so a local host (Vaadin, SWT, TeaVM) changes nothing.
   - `getClientAddress()` moves to `CubeApplication`: the host's address, or `null`.
2. **`remote.backend`: `RemoteApplicationSupport.clientHost()`** is the remote host: loads on virtual threads, the client's files over the socket, ciphered values with the connection's key, the storage the client holds, the signed address and the socket's address.
3. **`remote.backend`: `RemoteHosting<A>`**, made with the signing and a function that makes the application of a session id.
   - `attach(app, id)`, in the application's constructor, makes the support with its callbacks.
   - It makes each session: the first view, the life span, the first message, then `whenMade`. A making that fails, a checked failure included, releases what it made.
   - `withLimits(maxSessions, sessionTtlSeconds)` sets the registry's limits, as configuration gives them.
   - `release(app, releaseApp)` lets go once; afterwards the session leaves the registry.
   - `forEachApplication(action)` runs a notice on every live session, each on the scheduler; a failure is logged.
4. **`remote.backend`: `RemoteSigningKey.from(secret, label)`**: the key that signs session ids and addresses, 32 bytes, the same on every instance of one configuration. The label is the application's.
5. **`remote.backend.javalin`: `RemoteHostModule.contextPathsUnder(frontendDir, prefix)`** lists the frontends it serves.

The Store's remote application keeps only what is its own: its constructor, whether a session waits for its client (`keepsSessionWithoutConnection`), the sign-out notices, and the label of its key, which does not change. The framework's conformance application runs on the same pieces, so the fixtures test them.

## Consequences

- A remote application is its constructor (`attach`, then `useHost`), `getRemote()`, `keepsSessionWithoutConnection()` and `release()`, plus what is its own.
- The wire, the session ids and the signed addresses do not change.
- A local host may install a `ClientHost` too; the Store's do not yet.
