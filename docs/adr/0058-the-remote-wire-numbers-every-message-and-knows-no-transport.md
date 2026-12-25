# 0058. The remote wire numbers every message, and its host knows no transport

- **Date:** 2026-12-22
- **Status:** Accepted; amends [0023](0023-remote-channel-key-per-connection.md) and [0040](0040-a-scope-goes-as-a-patch-of-what-changed.md)

## Context

The remote channel's rules were checked one by one against a second implementation of the same protocol, client and host, with one set of conformance fixtures for both. Several gaps showed up:

- **A request could run twice, or be lost.** The client kept its request counter in the tab's storage, so a reload went on counting, but nothing told it which of its requests the host had run: after a drop it sent again what it had no answer to, and a request the host ran just before the drop ran again under a new id, or the host skipped one it never saw.
- **Background messages carried no `requestId`**, so the client could not tell what they followed.
- **The keep-alive was a message of its own** (`{"ping": true}`), with no id, outside the numbering, while the browser view already had a keep-alive event (`2`).
- **The first message after the handshake was optional**, so a reconnection that had nothing queued never sent the client's storage, and a session the host had to make again waited for the client's next click.
- **A session made again went to the root** when the page had no queued start, though the page knew where it was.
- **The alert was three fields** (`alertId`, `alertArgs`, and an `instanceId` that changed to show the same alert again).
- **`releasedViews` went only in the answer to a ping**, and `activeViews` every five minutes, whether anything had been lost or not.
- **The host was a Javalin controller.** The protocol's socket side lived in `DispatcherController`, so it could be tested only over a socket, and a server on another stack would have had to rewrite it.

## Decision

- **Every message carries `requestId`.** A client numbers its requests from `0` with each page; the handshake carries the last one it saw answered (`-1` when none) and `newPage`, `true` until one of the page's handshakes is answered. The host answers every message with the last request it ran — background messages too — and a handshake with the higher of that and the handshake's own (`-1` to a new page, whose count starts again). The client drops its queue up to there and sends the rest again. The counter in the tab's storage is gone.
- **The keep-alive is the browser view's event `2`**, numbered like any request. The handshake carries `ping: true`, and a ping is answered even when its id is a repeat.
- **The client sends its first message right after the handshake's answer**: the requests that waited, or a keep-alive. That message carries the storage, which never goes in a handshake's answer. A session the host makes starts with it.
- **The handshake carries the page's address (`path`)**; a session made again goes there, when signed, if the first message brings no start.
- **A message with a `clientKey` is always a handshake.** A message before an accepted handshake is refused with `unsupported-protocol` and `4002`; a `clientKey` the host cannot read makes it forget the connection's key and close with `4001`. A message that is not one of the protocol's (`RemoteProtocol.malformed`) is discarded.
- **The alert is one field**, `alertMessage: {id, args}`. The same alert shown again is the same value drawn again ([0056](0056-a-value-set-again-equal-is-no-change-and-a-prop-is-drawn-again-alone.md)).
- **`releasedViews` go in every message**, after the scopes. `activeViews` go in the answer to a handshake on a started session, with every view whole; nothing is sent on a timer.
- **The host knows no transport.** `RemoteDispatcher` (`remote.backend`) holds the socket side, over a `WebSocketConnection` (id, `sendText`, `close`, the client's address). The Javalin routes moved to `remote.backend.javalin`, which only adapts Javalin's sockets.
- **One set of fixtures.** `conformance/host` and `conformance/client` are the same files the second implementation runs. The host runs them in the process (`HostConformanceTest`) and over a real socket (`DispatcherControllerTest`); each client runs the client fixtures in its own runner, and a client without browser history skips the history ones.

## Consequences

- A request runs once across drops, reloads and reconnections, and a client always knows what the host ran.
- A reconnection always tells the host what the client keeps, and a session made again opens where the page was.
- The protocol's host side is tested without a socket, and another server stack needs only an adapter.
- Every client changed with the wire: a client of the earlier wire is refused, as the version did not change.
