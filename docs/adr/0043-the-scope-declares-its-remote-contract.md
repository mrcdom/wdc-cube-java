# 0043. The scope declares its remote contract, and the clients' side is generated

- **Date:** 2026-12-18
- **Status:** Accepted; amends [0004](0004-actions-are-guarded-scope-fields.md) (the event code is declared on the scope's action field); its `@Event` annotation and the check of the binding are superseded by [0045](0045-a-remote-event-is-a-final-field-of-the-scope.md) (the event is the value of a final field, and the presenter binds it); what the generator writes is amended by [0051](0051-the-generated-contract-sends-the-events-and-types-the-state.md) (a sender per event, the state typed)

## Context

A remote client fires an action by its event code and sends the values the action reads under their form data names ([0004](0004-actions-are-guarded-scope-fields.md), [0014](0014-server-driven-remote-views.md)). The code and the names lived only in the presenter's binding (`actionOf(row, 2, FormParam.asInteger("p.quantity"), ...)`), and each client repeated them by hand, with the scope's class id: React, Flutter, the TeaVM and SWT remote shells, Codename One and the probe, six copies. A code changed on the server, or a name misspelled in one client, showed only when that client's button did nothing.

## Decision

**The scope declares the contract.** Each action a client fires carries `@Event` on its field, with its code and the form data names it reads, in order: `@Event(value = 2, params = "p.quantity") public ActionOf<Integer> onModifyQuantity`. A prop the client writes back for the scope's sync carries `@FormField`. The class id stays the scope's `CLASS_ID`.

**The binding is checked against it.** `action(code, ...)`, `actionOf(code, FormParam, ...)` and `actionOf2(...)`, on the presenter's scope or on a segment, fail when the presenter is made unless the scope declares that code with those names in that order (`DeclaredEvents`). A declaration that contradicts itself fails too: two fields with one code, a field that is not an action, a number of names other than the action's values. Where the runtime keeps no annotations (teavm.web), the check is off: the same presenters run on a JVM in the tests.

**The clients' side is generated** from the declarations by `GenerateViewContract` (`store.scripts`): `view-contract.ts` (React), `view_contract.dart` (Flutter) and a `StoreViewContract` in Java 8 syntax for the TeaVM, SWT, Codename One and probe clients. Each scope gives one group of constants: `CLASS_ID`, one per event named after its field (`ON_MODIFY_QUANTITY`), one per form data name (`P_QUANTITY`), one per form field (`F_USER_NAME`). The files are committed; `ViewContractTest` fails while they do not match the scopes. The views use the constants, never a literal.

The browser view's events (`-1`, `-2`, `1`, `2`) are the protocol's, declared on the framework's `BrowserScope` and handled by each bridge; the store's contract holds the store's scopes.

## Consequences

- A code or a name changed on the server breaks every client's build, or the staleness test, instead of a button.
- The presenter cannot bind an event the scope does not declare, nor read other values than the declared ones.
- The scope reads as the whole remote contract of its view: what it shows (its props) and what the client may do (its events).
- A new scope or event means running the generator, like a new text in the catalog.

## Alternatives considered

- **Read the presenters' source**: no change to the scopes, but the generator depends on how the bindings are written (a row bound through a local variable needs the variable's type).
- **Record the bindings at run time**: walks the screens with a database to find them, and sees only the scopes a walk reaches.
