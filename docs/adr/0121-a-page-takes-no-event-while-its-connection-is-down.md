# 0121. A page takes no event while its connection is down

- **Date:** 2026-12-28
- **Status:** Accepted; amended by [0143](0143-a-views-form-is-taken-whole-and-a-page-down-keeps-nothing-of-before.md): a page is down only once a handshake of it was answered, and what its views set before the drop is dropped with the files it names; by [0153](0153-what-a-bridge-takes-and-sends-around-a-drop.md): a pick of files while down keeps none

## Context

When a remote page's socket drops, the page shows that it is not connected (the browser scope's `error`, the reconnection's countdown), but the bridge still took what the user did meanwhile: each event got a request id and waited in the queue, and once a handshake was answered every one of them went out, in order. A "Delete", then a "Cancel", then a menu link clicked while the page said "not connected" ran together, minutes later, against a screen the user no longer saw. A Back or Forward meanwhile was queued the same way, and ran after the reconnection.

A page can hold its own screen while it is down (a shade, everything else inert, a filter on the window's events), but it cannot stop everything: a synthetic click that is not cancelable still follows a link, and a timer, a promise or a call from the console reaches a view's emitter with no DOM event at all. Only the bridge sees every event.

## Decision

- **While not connected, the page takes no event of its views.** "Not connected" is from the moment the socket drops until a handshake is answered: the span in which the page shows that it is not connected. A page that never connected yet is not down: its start waits for the first connection.
  - A view's `submit` and `submitSilent` are refused: no request id, nothing queued, and the form fields set for it are dropped. A form field set meanwhile is not kept either. Both say whether the event went (`true`/`false` in TypeScript, Dart and TeaVM; `-1` from the Java client's `submit`).
  - The page's own requests (its start, the keep-alive) are not refused.
  - What went before the drop and saw no answer still goes again after the handshake, as before: the rule is only about what starts while the page is down.
- **A Back or Forward meanwhile is not sent, then or later.** The browser stays at the entry it went to, and the next address the host gives (the answer to a handshake on a started session brings it) takes that entry's place (`replaceState`), so the page and the host agree again. The host keeps its own state: it never navigates from the handshake's `path` on a session it has.
- **No hook.** The page already shows the connection's state from the browser scope's `error`; the bridge tells no view that its event was refused.
- Every client bridge follows it: TypeScript (and the React and Solid bridges over it), the Java client, TeaVM, Flutter and Codename One. The conformance fixture `client/29-no-event-while-the-connection-is-down.json` shows it, and `client/15-back-across-a-drop.json` now shows the Back that goes nowhere.

## Consequences

- Nothing the user does while the page says it is not connected runs later. Once the connection is back, the views are drawn again from the host's scopes, and the user acts on what they see.
- A Back made while down is lost: the page returns to the host's address. The entry the browser went back to now holds the host's address, so it may appear twice in the history.
- The wire does not change, nor the host: the rule is the clients'.

## Alternatives considered

- **The host goes to the page's address.** The handshake already carries the page's `path`, and a host that has the session could navigate there when it differs from its own. But that is the Back running later, which is what the rule avoids, and it would make the host navigate from a handshake.
- **A hook for refused events** (`onRefused(vsid, event)`). More API in every bridge, for a case the page's connection notice already covers.
