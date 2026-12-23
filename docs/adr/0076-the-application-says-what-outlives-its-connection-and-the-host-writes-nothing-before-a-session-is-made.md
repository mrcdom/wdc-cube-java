# 0076. The application says what outlives its connection, and the host writes nothing before a session is made

- **Date:** 2026-12-23
- **Status:** Accepted

## Context

A comparison with the same framework on another platform found where the remote host still left to chance whom a connection's message reaches, and when:

- **An invalid client key from a connection replaced meanwhile** cleared the key of the connection that replaced it.
- **The answer that made a new session** was written inside the connection's lock, so a close or a take-over waited for the write.
- **A change made while a new session's first message ran** could go out in a background flush before the answer that made the session, to a client that had no session yet.
- **A socket that closed with no notice** still counted as busy, so the sweep never let its session go.
- **Two writes on the Javalin socket** were not serialized by the connection, and a write on a closed socket passed in silence.
- **The `session/init` refusal at capacity** went out as `text/plain`, with a JSON body.
- **An `enum` in a scope** went out as `{}`: its constants are static fields, which the serializer skips.
- **Which session outlives its connection** was a rule of the registry (a user signed in), which the application could not say.

## Decision

- **A connection acts only on its own session.** An invalid client key clears the key only when the connection that sent it is still the session's.
- **No answer is written inside the connection's lock.** The answer that makes a session is built inside it and sent after, as the answer to an existing session already was.
- **Nothing goes out before the answer that makes a session.** While it is due, the background flush writes nothing; what changed meanwhile goes in that answer.
- **A closed socket is idle.** `WebSocketConnection.isOpen()` (open by default) says so, and `claimIfIdle` reads it.
- **The Javalin connection writes one message at a time,** and a write on a closed socket throws `UncheckedIOException` wrapping an `IOException`: `sendText` declares no checked exception.
- **The refusal at capacity is JSON,** its content type set before the check.
- **An enum goes by its constant's name.**
- **The application says whether its session outlives its connection:** `RemoteApplication.keepsSessionWithoutConnection()`, `false` by default; the Store answers whether a user is signed in. The immediate release mode stays the registry's, combined where it is used. The registry's `triggerImmediateFlush` is `flushSoon`: it waits a minimum gap before it wakes the flush.

## Consequences

- A test per case: `ConnectionRaceTest` (the replaced connection's key, the close during the answer, the change before the answer, the socket closed with no notice), `JavalinConnectionTest` (a closed socket, two writers, the refusal at capacity), `ScopePatchTest` (the enum) and the Store's `RemoteSessionLifecycleTest` (only a signed-in user's session outlives its connection).
- Two writers on this Jetty already come out whole without the lock; the lock keeps it so for any server.
- The client fixture `client/24` (a key pair the browser cannot make) runs on every bridge: each one stops, with the insecure text in the browser's alert, sends nothing and does not reconnect; a failure to send the handshake is not taken for it.
