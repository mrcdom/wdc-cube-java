# 0040. A scope goes as a patch of what changed

- **Date:** 2026-12-17
- **Status:** Accepted; amends [0023](0023-remote-channel-key-per-connection.md) (the protocol version is 2); amended by [0058](0058-the-remote-wire-numbers-every-message-and-knows-no-transport.md)

## Context

On the remote channel, every change to a scope sent the whole scope again: setting one prop marked the view dirty, the host wrote every public field, and the client replaced what it had ([bridge-skeleton-protocol.md §11](../bridge-skeleton-protocol.md#11-scope-serialization)). The framework's answer to large scopes was to split them: segments and rows are scopes of their own, each with its own view, so a change in one row sends only that row.

That answer depends on discipline. In an application built on the framework, the scopes were not split. One scope held a whole screen: a form, its lists and its flags. Each keystroke that reached the server, and each flag that flipped, sent the whole screen to the browser again. The cost grows with the size of the scope, not with what changed.

The host already knows what changed. Every observed field is a `Prop`, and every change goes through `Prop.set`. Only the message to the view was lost: `set` told the scope that something changed, not what.

## Decision

**A scope goes whole the first time its view writes it, and after that as a patch of the props changed since the view's previous write.**

- **A clock of changes.** `Scope` keeps a global counter. `Prop.set`, and a value given back by a failed navigation (`restore`), stamp the prop with its next tick, once the value is in place. `setSilently` does not stamp: what wrote it, the client typing, already has the value. `Scope.update()` stamps the whole scope.
- **The view remembers where the client is.** `RemoteViewImpl` takes `Scope.stamp()` before it reads the values, and writes the props stamped after its previous write. A change the write misses is stamped after the stamp it took, so it goes in the next write. A value may go twice; none is missed.
- **On the wire, `"~": true`** after `"#"` marks a patch. The client merges it field by field: a field present replaces the one before, `null` removes it, an absent field stays. A field the whole scope would omit (null, blank, a segment no longer held) goes as `null` in a patch, under the name it would have used (`contentViewId`, `rowsViewIds`).
- **The whole scope goes again** on the first write of a view, on `update()` (something changed inside a value, and no prop saw it), and when the client may have lost or misread what it had: reconnection, start, and an event to an unknown vsid (`RemoteViewImpl.resend()`).
- **A field that is not a prop goes in every write.** Nothing tells when it changed.
- **Children are tracked by field.** A view releases the views it no longer refers to when it is written. A patch rewrites only some fields, so each view keeps the views it refers to per field, and replaces only the entries of the fields written.
- **Protocol version 2.** A version 1 client would apply a patch as a whole scope and lose the fields the patch did not carry. The host speaks only version 2 and refuses version 1 with `unsupported-protocol`, as the handshake already does for any other version ([0023](0023-remote-channel-key-per-connection.md)). The handshake and the cryptography do not change.

## Consequences

- What travels after a change is proportional to what changed, field by field. A screen that is one scope pays for the field that changed, not for the screen.
- The granularity is the prop. A `Prop<List<Struct>>` still goes whole when the list changes. For large lists, rows as segments (`Prop<List<XxxRowScope>>`) remain the answer: each row is a view, written and patched on its own.
- A dirty view with nothing to patch writes nothing.
- The local technologies (Vaadin, SWT, teavm.web) are not affected: they redraw from the scope, which they hold.
- Every remote client merges patches: the React, Flutter, TeaVM and Java bridges, and the Codename One shell. The client conformance fixture `04-scope-patch.json` checks the merge on the bridges that run the fixtures.
- A one-time message the view consumes while drawing is no longer sent again with every write of its scope, only when it changes.

## Alternatives considered

- **Diff on the server against the last JSON sent.** This would catch fields that are not props, and changes made in place. But it keeps a copy of every scope of every session in memory, and still serializes the whole scope on every change, only to discard most of it. The props already know what changed.
- **Deep diff (JSON Patch) of collections.** This would send one changed item of a list instead of the list. It costs a comparison on the server and a patch interpreter in five clients, for what segment rows already give.
- **Documentation only: tell applications to split their scopes.** Splitting stays good practice for lists. But the cost of not splitting should be proportional to the change, and the framework can arrange that without asking anything of the application.
