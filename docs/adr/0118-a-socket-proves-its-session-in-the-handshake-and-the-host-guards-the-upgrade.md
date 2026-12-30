# 0118. A socket proves its session in the handshake, and the host guards the upgrade

- **Date:** 2026-12-28
- **Status:** Accepted; amends [0040](0040-a-scope-goes-as-a-patch-of-what-changed.md) (the protocol version) and [0023](0023-remote-channel-key-per-connection.md) (what the key protects); amended by [0143](0143-a-views-form-is-taken-whole-and-a-page-down-keeps-nothing-of-before.md): a session is counted for its address as it is made, and a handshake never waits for a session being made

## Context

The remote channel had five weak points:

- **The session id was in the URL.** The socket opened at `/dispatcher/<session id>`, and the id is the session's credential: whoever has it can take the session over. URLs go into the logs of proxies, load balancers and monitoring, where an id stays readable long after the page closed.
- **The host checked no `Origin`.** A page of another site could open a socket to the host in the user's browser.
- **One client could fill the host.** `maxSessions` limits the sessions of everyone together. A single address asking for sessions without end took every place, and a socket that never sent its handshake kept its slot.
- **The key agreement is not authenticated.** The ECDH exchange of each connection guards against someone who records the traffic, not against someone between the two ends. Nothing said so, and nothing refused a socket that did not come over TLS.
- **The CI ran actions by tag.** A tag can be moved to other code.

## Decision

- **Protocol 3: the handshake carries the session id; the path, only its route.** The route is the id's part before the dot. The id is `route.signature`, and the signature is the secret. The socket opens at `/dispatcher/<route>`, and its handshake carries `"appId"`, the whole id. The host takes the socket as the session's only when the id is signed by it and its route is the path's; otherwise it closes it with `4001`. A second handshake naming another id is closed the same way. Until its handshake the socket belongs to no session, and one that sends none in 10 s is closed with `1008`. A download's address has the route too, `/dispatcher/<route>/download/<n>?exp=&sig=`, and its own signature authorizes the file. The route keeps the proxy's affinity, since it is still the first segment after `/dispatcher/`. A version 2 client names its session in the path alone, which a version 3 host no longer reads; the host refuses it as out of date.
- **The host guards the upgrade** (`UpgradePolicy`, in `remote.backend.javalin`), before any socket opens, with `403`:
  - an `Origin` that names neither the request's own host (same host and port) nor one the application allows (`RemoteHostModule.withAllowedOrigins`; the Store passes its CORS settings) is refused. A request without `Origin`, from a desktop or mobile client, passes;
  - with `withTlsRequired(true)` (`[server] requireTls`), an upgrade that came neither with an `https` scheme nor with `X-Forwarded-Proto: https` from a trusted proxy is refused. A loopback client always passes, for local development.
- **Each client address has its share** (`RemoteHosting.withAddressLimits`). The address is the one `TrustedProxies` resolves (ADR 0073):
  - at most `sessionsPerAddress` live sessions (default 50, so an office behind one NAT fits); the next one is closed with `4003` for that address only;
  - at most `sessionInitsPerMinute` session inits a minute (default 60); the next gets `429` with `Retry-After`;
  - `0` turns a limit off. The count per minute is `PerMinuteLimit` of `framework-commons`, which the sign-in's limit per address now uses as well.
- **The documents say what the key protects.** The connection key guards against a passive observer; TLS guards against an active one. Production serves HTTPS only and turns `requireTls` on.
- **The CI pins every action to the commit of its release**, with the tag in a comment, reads the repository only (`permissions: contents: read`), and Dependabot proposes each new release.

## Consequences

- No access log records a session id: the route in the URL opens nothing without the signature, which never leaves the messages.
- Every client changes together: the TypeScript, TeaVM, Flutter and Java bridges and the Codename One shell send `appId` and connect to the route, and the conformance fixtures speak version 3 (`host/16-a-handshake-proves-its-session.json` refuses a handshake without its id). A page cached from before the change is told it is out of date and reloads.
- Many sessions from one address (a load test, a browser check suite behind one proxy) need the limits raised or turned off.
- The limits per address are each instance's, as the sign-in's are (ADR 0073): a session init carries no route, so a proxy spreads them over the instances, and with N of them an address may make up to N times the limit. Where that matters, the proxy limits `/api/session/init` per address, as the compose setup does for `/api/auth`.
- The compose setup is plain HTTP and keeps `requireTls` off; a deployment behind a TLS proxy turns it on.

## Alternatives considered

- **Keep the id in the path and tell operators to mask it in their logs.** It costs no protocol change, but every proxy, balancer and monitor on the way must be set right, and one left wrong leaks every session that passes.
- **Count only the session inits per minute.** A client that keeps sessions alive could still pile them up over their lifetime; the count of live sessions closes that.
- **Refuse plain HTTP always.** Local development and the test setups run without TLS; the setting keeps them working, and loopback always passes.
