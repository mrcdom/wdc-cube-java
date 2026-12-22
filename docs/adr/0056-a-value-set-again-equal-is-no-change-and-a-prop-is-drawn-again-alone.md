# 0056. A value set again equal is no change, and a prop is drawn again alone

- **Date:** 2026-12-22
- **Status:** Accepted; amends [0040](0040-a-scope-goes-as-a-patch-of-what-changed.md)

## Context

Since [0040](0040-a-scope-goes-as-a-patch-of-what-changed.md), a scope goes as a patch of the props changed since the view last wrote it. A prop changes when `set` is given a value that is not `equals` to the one it holds. Two cases still sent more than what changed:

- **A struct with no value equality.** The structures the scopes carry (`ProductInfo`, `PurchaseInfo`, `ReceiptForm`, `ReceiptItem`) compared by identity. A list loaded again with the same data was a different value, and went to the client again. After a purchase the Home loads its products again: the whole list went out, unchanged. The Home loads up to 1000 products, about 80 bytes each.
- **A redraw with no different value.** The only way to draw again a value that did not change was `Scope.update()`, which sends the whole scope. The Store used it three times. Two did nothing: they followed `set`s on a presenter's first navigation, whose first write is whole anyway. The third sent the whole root scope to show the same message again.

## Decision

- **The structures a scope carries are equal by value.** Each one implements `equals` and `hashCode` over its fields; a record already does. `ScopeStructEqualityTest` fails when a structure the view contract finds in a scope compares by identity. A structure that stays inside the presentation and is changed in place (the cart's `CartItem`) is not one of them, and keeps its identity.
- **`Prop.touch()` draws one prop again.** It stamps that prop and asks for the redraw, with the value it holds: for the same value shown again (a message that repeats), or a change inside a value that `set` could not see. A remote client gets that field alone. Nothing is journaled, since the value does not change.
- **`Scope.update()` is for what no prop holds.** A change a prop can name is drawn with `touch()`.

## Consequences

- A load that brings back what the screen shows already sends nothing.
- A message shown again costs its field, not the scope.
- The Store calls `update()` nowhere.

## Alternatives considered

- **Compare each field with the JSON last sent, per view.** This also covers a value that goes and comes back between two writes (A, then B, then A), and fields that are not props. But it keeps a copy of every scope of every session, and serializes the whole scope on every change, as [0040](0040-a-scope-goes-as-a-patch-of-what-changed.md) found. Value equality catches the case that happens, a load that brings the same data, without either cost.
- **Records for the structures.** Records are equal by value, but the presentation's structures keep public fields that the views read and the mapping code fills.
