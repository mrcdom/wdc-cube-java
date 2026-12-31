# 0155. A session is made without its first navigation, and a message that does not go gives back what it took

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0069](0069-what-the-platform-shapes-and-what-is-kept-on-purpose.md) and [0074](0074-a-write-takes-the-turn-when-free-and-never-reads-the-presenters.md)

## Context

- **The first navigation ran inside the making.** `RemoteHosting` started the session, its first navigation included, inside the registry's `computeIfAbsent` and, with a limit to sessions, under the registry's capacity lock. Every session made meanwhile waited for the slowest first navigation. A failure released the session from inside the map's computation, so the registry kept a `ThreadLocal` of the session being made, for its removal not to touch the map while it was filled.
- **A message that did not go lost its file requests.** Writing a message took the file requests off their queue. A message kept from going (a navigation under way) or failing did not put them back, and the read waited for a request no client got. A handshake's answer carried them too, although the client reads them with the key that answer gives.
- **A registry with no life span gave its sessions none.** With `sessionTtlSeconds = 0` (no session outlives its connection), each session's own life was zero as well, so the sweep took a connected session for an expired one.
- **A form that failed in the application let its events run.** A view whose form data the presenter could not take was refused only when the client sent what the view cannot read. When the presenter's own code failed, the view's events ran on a form taken in part.
- **The host had three locks.** Beside the message lock and the write lock, a host lock was held by every body run as an action (`exclusively`) and by the writes of the computed state. The flush tried it, so an action off a message (a download fetched) held the flush back, and the handshake needed the write lock to stay ahead of it.
- **The browser's content was computed at every write.** It was the root presenter's scope, read again at each write, and a write during a request's events had to be kept from it: a navigation halfway had no root presenter, and the browser would have let go of every view.
- **A message that did not go reset the session.** It sent every view whole again, with the address and the live views, as after a reconnection, although it had taken only some of them.

## Decision

- **Making a session only records where it starts.** `RemoteApplicationSupport.start` keeps the connection's key, the client's storage, its locale and the address it is at. Its first navigation runs with its first answer (`sendCreationResponse`, or the first `sendResponse` when another connection's message comes first), under the message lock, out of the registry's making. A first navigation that fails releases the session and throws `SessionNotStarted`; the dispatcher closes the socket with `1011 session_not_made`, as for a making that fails, and the client makes the session again.
- **The registry releases a failed making.** A making that fails throws `SessionNotMade`, which carries the application. The registry releases it once out of `computeIfAbsent`, and throws the making's failure in its place. The `ThreadLocal` is gone.
- **File requests go back.** `RemoteClientFiles.takeRequests()` takes them for a message; a message that does not go puts them back (`Requests.putBack()`), except a read that ended meanwhile. A handshake's answer carries none: they go in the message after it.
- **A connected session keeps its whole life.** `setLifeSpan` takes a life span that is none or not above zero as the default. `sessionTtlSeconds = 0` still means that no session outlives its connection: it waits only the grace after a drop.
- **A view whose form fails runs none of its events.** A failure of the application's code while it takes a view's form data puts the view among the refused, as a form the client got wrong does, and the view is drawn again.
- **Two locks and a mark.** The message lock holds one message, a handshake, the start or a flush at a time. The write lock holds one write at a time. The flush only tries the message lock; finding it taken while a message's events run (`dispatching`), it writes their progress under the write lock alone, with no computed state. A body run as an action takes the application's turn and nothing more. The start of a request's events takes the write lock to set its mark, so no write is halfway when they start.
- **The browser's content is set once.** `RemoteBrowserPresenter.commitComputedState` sets it to the root presenter's scope the first time there is one. The root is on every path and every navigation keeps it, so the content never changes after. The computed state runs only in the turn, never while a request's events run, so no guard is needed for the content.
- **A message that does not go gives back only what it took.** Writing it records the address and its publications, the live-views mark, the views released and the views written. When it does not go, the address and the mark come back, the released views go back on their queue, each view written goes whole in the next message (`RemoteViewImpl.redraw()`), each view taken is owed again, and the storage's changes and file requests go back as before. Nothing else is reset.
- **`resend` and `redraw`.** `RemoteViewImpl.resend()` only makes the next writing whole; `redraw()` makes it whole and marks the view dirty. A reconnection, a refused form or event, and a message that did not go redraw.
- **Smaller points.** A binary frame is read only from the connection the session is attached to, the one its file requests went to. A second `init` of a started registry is refused with `IllegalStateException`. The protocol says what a refused handshake does: only a `clientKey` the host cannot read makes it forget the key of the session's connection; an `appId` it does not accept proves no session, and no session changes.

## Consequences

- A slow first navigation holds back its own session, not the making of others.
- A message that does not go costs the views it took, not the whole session.
- [0069](0069-what-the-platform-shapes-and-what-is-kept-on-purpose.md) no longer keeps the reset on purpose; [0074](0074-a-write-takes-the-turn-when-free-and-never-reads-the-presenters.md)'s message kept from going gives back what it took.
