# 0066. A remote message runs whole, and a session without a user waits for its client

- **Date:** 2026-12-23
- **Status:** Accepted

## Context

A comparison with the same framework on another platform found points where the remote host could do better:

- the key that signs session ids and addresses went to the host through a system property, and each session read it from the application's host callbacks;
- a page that is not new, whose session the host made again (a drop, an expiry, a restart), kept the views of the session before: the answer that started the new one did not list the views it has;
- a session without a user was released the moment its socket closed: on a host with a limit to sessions, a network that dropped for a moment cost the page its place, and its reconnection got `4003`;
- with a limit, the check and the making of a session were two steps: sessions asked for at once all passed the check, and the limit;
- a request's events released the host's lock while they ran, so a handshake, the session's start or another message could come between them and their answer;
- the flush, which shows what an action changes while it runs, sent what a navigation changed before the navigation was accepted: a screen half built, or one its failure then undid;
- the handshake carried `"ping": true`, which the host echoed and no client read; the keep-alive, the browser view's event 2, waited for the turn of the actions like a step of the user's;
- the mark that the address must be read again was taken down after the address was read: a navigation accepted meanwhile lost its mark.

## Decision

- **The registry holds the host's signatures**: `RemoteApplicationRegistry(security, factory)`, from which the dispatcher, the session-id route, the module and each session take them. The key goes to `RemoteAppSecurity.withKey(...)` or, as the configuration writes it, `withEncodedKey(text, setting)`, which names the setting when it refuses. A session id goes to the logs as the first 8 characters of its random part and `…`, `-` when there is none.
- **The answer that starts a session made again lists its views** (`activeViews`), after the scopes, when the page's handshake said it is not new. Listed before the start, they would be the browser's alone, and the client would let go of the views the session is about to send again.
- **A session that does not outlive its connection waits 30 s for its client** (`RemoteApplicationSupport.GRACE_AFTER_DROP`) once its socket closed: one without a user, or any when `sessionTtlSeconds = 0`. The expiry sweep releases it then, if no socket took it; one that signed in meanwhile gets its whole life. A session made for a connection that closed while it was made waits the same.
- **With a limit, the check and the making of a session are one step**, under a lock; without one, nothing changes.
- **One message of a session runs at a time, from its start to its answer**: a lock of its own, taken first, before the application's turn and the host's lock, and never inside them. The handshake, the session's start and every message take it; the flush does not, and shows the events' progress through the write lock.
- **The flush waits for a navigation to end** (`CubeApplication.isNavigating()`): the session is tried again at the next tick, and the screen then goes with its address. A navigation that failed shows nothing.
- **The handshake has no `ping`**, nor its answer. **The keep-alive is bound unguarded** (`Event.bindUnguarded`): it runs as it comes, outside the turn of the actions, and publishes no address. A message with no form data syncs nothing and does not wait for the turn either.
- **The address's mark is taken down before the address is read**, and put back if reading it fails; it is `volatile`.

## Consequences

- The conformance fixtures lose `ping`; the handshake fixture's last step is the keep-alive.
- A keep-alive behind a slow message still waits for that message: one message runs at a time. It no longer waits for an action the server runs off the messages.
- A scope whose `CLASS_ID` is another scope's, or the browser's, is refused when it is drawn. In a request the host shows the unexpected-error alert (`RemoteDispatcher.deliver`); the later writes of the session keep failing while the scope is on the screen. The build's `ViewContractTest` finds the case first.
- `sessionTtlSeconds = 0` no longer releases a session the moment its socket closes: it waits the 30 s.
