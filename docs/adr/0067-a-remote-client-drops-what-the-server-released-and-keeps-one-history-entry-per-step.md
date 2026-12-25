# 0067. A remote client drops what the server released, and keeps one history entry per step

- **Date:** 2026-12-23
- **Status:** Accepted (amended by [0075](0075-a-released-presenter-runs-and-asks-nothing-and-a-scope-declares-its-rows.md) and [0102](0102-an-address-may-take-the-place-of-the-current-history-entry.md))

## Context

A review of 2026-12-23 found points where the remote clients could do better:

- a view the server released while it was on the screen was kept, and never dropped once it left the screen: its binding stayed for the life of the page;
- `activeViews` dropped only the views not on the screen, and a view the server sent again after releasing it (a session made anew hands out the ids of the one before) could still be dropped later;
- an action that shows its progress sent addresses before its answer: each one made a new entry in the browser's history, so Back walked through the progress of one click;
- the handshake carried `"ping": true`, which the host no longer reads ([0066](0066-a-remote-message-runs-whole-and-a-session-without-user-waits-for-its-client.md));
- an event a view fires without the user (the purchases panel saying how many rows fit) went as a click, and showed the page busy each time the view measured itself.

## Decision

- **The client's collector follows the server.** `released(vsids)` drops each view now, or, when it is on the screen, as soon as it leaves it (`releasedByServer`). `active(vsids)` releases every view the server does not list, the browser's view apart. A view the server sends again is alive (`sent(vsid)`), whatever it said before. The same in the React, Flutter and TeaVM bridges, the Java client (which has no screen: it drops the views `activeViews` does not list) and the Codename One shell (a released view goes once a drawing takes it off the screen). The client does not collect on a timer of its own: the server is the authority on what lives.
- **One entry in the browser's history per step of the user's.** A step is a request of the user's; the message that answers its first request still open ends it. The first new address of a step makes its entry (`pushState`), and the later ones (progress, the answer) take its place (`replaceState`). A dropped socket ends the step: its request goes again and makes no step of its own. The page's first address and the answer to a Back or Forward take the place of the entry, as before.
- **The handshake has no `ping`**, in every client.
- **The scope declares the event a view fires without the user**: `eventOf(3, FormParam.asInt("p.capacity")).silent()` (`ScopeEvent.isSilent()`). The generated emitter sends it with `submitSilent` (React, Flutter) or `EventSink.sendSilent` (the Java clients; the TeaVM bridge does not show the page busy for it, and the clients with no busy state send it as any other). The purchases panel's `onItemSizeCapacityChanged` is the one.

## Consequences

- Fixtures `client/16` to `client/20` (active views, a session at capacity, a session made anew, the address of a step, a step across a drop and two steps) run in the React, Flutter and TeaVM bridges and the Java client; the Java client skips the two of the history, as it skips 14 and 15: it has no browser history.
- `EventSink` has a method more: each Java client implements `sendSilent`.
- The Codename One shell's collector has no test of its own: it needs a form on the screen. The bridge's are covered by the fixtures.

## Alternatives considered

- **A timed collection in the client** (a sweep every few seconds, with views a parent holds kept by reference): left out. The server already says what it released and what it has; a second authority in the client would add the cases where the two disagree.
- **A `silent` argument on each factory** (`eventOf(code, param, silent)`): a boolean in a declaration reads as nothing; `.silent()` names what it marks.
