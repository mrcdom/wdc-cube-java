# 0143. A view's form is taken whole, and a page that went down keeps nothing of before

- **Date:** 2026-12-30
- **Status:** Accepted; amends [0114](0114-an-address-may-take-the-place-of-the-entries-back-to-where-a-place-began.md), [0118](0118-a-socket-proves-its-session-in-the-handshake-and-the-host-guards-the-upgrade.md), [0121](0121-a-page-takes-no-event-while-its-connection-is-down.md) and [0126](0126-a-form-field-is-one-declaration-of-the-scope.md)

## Context

Some cases of the remote channel came out wrong:

- A view's form was taken a field at a time, and a name no field or event of the view reads was dropped with no word. A value that did not convert, after others, left those taken; the view was sent again, and its events ran anyway, so a Save wrote what was there before.
- A burst of sessions from one address passed its limit: the address was counted once the connection was attached, after the session was made.
- A refusal for an address said the server was full.
- A handshake that came while its session was being made, for another connection, was answered as one with no session; the message after it found the session made, and the connection was never attached to it: its answers went nowhere.
- A step back over several entries (ADR 0114) wrote the address that came meanwhile in the entry being left, and the older one in the entry it came to; a list given as the places' names that was no list of texts named letters.
- A page that went down kept what its views had set for an event that had not gone, and the files they named; a page that never connected counted as down; and the attempt went off the screen when the socket opened, before the page took events again.

## Decision

- **A view's form data is taken whole or not at all** (`Scope.sync`): every name is a field of the view or a value one of its events reads, and every value converts, or none is taken (`ClientInputException`), none of that view's events in the message runs, and the view goes again as it is; the message's other views go on.
- **A session is counted for its address as it is made**, under the same lock as the check (`RemoteApplicationRegistry`), and **a refusal for an address says so** (`CapacityExceededException.perAddress`).
- **A handshake never waits for a session being made.** It is answered as one with no session; the connection's next message attaches the connection to the session, made from it or found made meanwhile, and its answer carries every view whole, with the address, when the session's first answer went to no connection.
- **A step back the page took holds the newest address**: while its `popstate` has not come, an address the host gives waits, and is the one written in the entry it lands on; the page never writes in the entry it is leaving. `uriReplaceUnder` is read only as a list of texts. `TestHistory` sees the last 32 entries, as a browser does.
- **A page is down only once a handshake of it was answered.** When it goes down, the form fields its views set for an event that has not gone are dropped, with the files they name; an event refused while down forgets its files; a page that stops forgets them all. The attempt stays on the browser's scope, with no time left, from the socket's opening until the handshake is answered. The page's start carries its address whatever the connection.

## Consequences

- A field written with a wrong name in a view is found at once: the view goes back as it was, and the log names the field.
- A reload while the session is being made draws the screen one round trip later, in the answer to the page's next message, and holds no thread meanwhile.
- The same rules hold in the TypeScript, TeaVM, Flutter and Java bridges, and in the conformance fixtures `client/15`, `client/28`, `client/29` and `host/17`.
