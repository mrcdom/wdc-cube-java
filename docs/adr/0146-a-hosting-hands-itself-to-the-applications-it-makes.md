# 0146. A hosting hands itself to the applications it makes

- **Date:** 2026-12-30
- **Status:** Accepted; amends [0106](0106-a-remote-application-installs-its-host.md)

## Context

A remote application needs its hosting twice: in its constructor, to attach to it, and in its `release()`, to be let go of through it. The hosting makes the application, so an application that held no static hosting had to close the circle by hand, an `AtomicReference` filled after the hosting was made, and each application following the reference copied the trick. The static was not gone either: the Store's `RemoteHostBootstrap` kept the hosting in a static field for the notices of the users' sessions, and the javadoc of `RemoteHosting` still showed a static.

## Decision

- **The hosting hands itself to its factory**: `new RemoteHosting<>(security, (hosting, id) -> new App(id, hosting, ...))`. The constructor attaches with it, `hosting.attach(this, id)`, and keeps only the `RemoteApplicationSupport` it gives.
- **The support lets the session go**: `support.release(releaseApp)` runs once, whatever comes first (a close, the expiry, the client gone elsewhere). It closes the session to sockets, releases its browser presenter, runs `releaseApp` (the application's own presenters) and takes the session out of the registry. The application's `release()` is `this.support.release(super::release)`. `RemoteHosting.release(app, releaseApp)` is gone, as one way of doing it.
- **Whoever makes the hosting keeps it, in an instance.** The Store's `RemoteHostBootstrap` is an instance the backend makes (`BackendServer`) and hands to its `BusinessContext`, whose listeners of the users' sessions are bound to it (`remoteHost::signOutUser`).

## Consequences

- An application holds one field for the remote side, its support, and nothing static.
- Two servers in one process, or two hostings in one test, stay apart without any care of the application.
- A test that makes a hosting writes it in one line: `new RemoteHosting<>(security, (hosting, id) -> new App(id, hosting))`.
