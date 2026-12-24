# 0084. A presenter's slot is required, and the core holds at its edges

- **Date:** 2026-12-24
- **Status:** Accepted; amends [0083](0083-the-store-does-what-it-says-on-the-way-out-and-at-the-edges.md) (a presenter offered no slot no longer refuses the navigation) and [0069](0069-what-the-platform-shapes-and-what-is-kept-on-purpose.md)

## Context

A review of 2026-12-24 of the core found:

- **A presenter offered no slot refused the navigation in silence** ([0083](0083-the-store-does-what-it-says-on-the-way-out-and-at-the-edges.md)). The slot never comes from the address: the parent puts it in the intent in the same navigation, before the child runs. The only way to have none is a parent that forgot it, a mistake in the code, and the refusal undid the navigation without saying why.
- **A dialog that could not come up lost the answer before it.** When the next dialog failed to show, the user's answer did not reach its presenter, and the queue was left with a dialog no one could answer.
- **Releasing an application let its deliveries run.** A call kept running to its end, and one waiting for a slot still ran; their answers were then dropped.
- **The intent and its parser logged through `java.util.logging`**, with the whole stack for a number that did not read, where the rest of the core uses `Log`. The parser took a charset that could be `null` (the platform's default) and wrote inside the caller's `byte[]`.
- **What a remote client writes silently** could replace an empty list of rows (`scopes()`), and the failure did not name the field.
- **Some failure texts had two forms** for the same failure (an event code bound twice, declared twice, held by no field; the places of an application; a ciphered value with no remote client; the logs of a release and of `commitComputedState`).
- **An application had to implement what most do not need**: `updateHistory`, the two client storages and a presenter's `publishParameters` were abstract, and a test application answered `null` for its storages.
- **Dead code and too wide a reach:** `ArrayUtils` had no caller; `fragment` was a field subclasses wrote directly; `getLastPlace` was public, read from outside by the remote host.

## Decision

- **The keys' `parentSlot()` never answers `null`.** Reading a slot no parent offered throws an `IllegalStateException` that names the place, `cart: no slot was offered by its parent`; it is the one getter of the keys that throws, as the slot is the one name that does not come from the address. No presenter keeps an `ownerSlot` or checks for one: each reads the slot where it shows its scope, `keys.parentSlot().setScope(this.scope)`, on every `applyParameters`. The navigation fails, and is undone, through the path of a failure, which logs it and shows the unexpected error where the navigation came from an action.
- **The answer of a dialog always arrives.** If the next dialog cannot come up, that is the application's unexpected error, the queue is emptied and the dialog taken off the screen; the answer still goes to the presenter that asked.
- **Releasing an application stops its deliveries.** The calls running are interrupted, a call waiting for a slot runs nothing, and none of their answers is applied.
- **The intent and the parser log through `Log`**, a warning with the failure's message. The parser reads UTF-8 by default, from a `String`; the overloads that take a charset and a `byte[]` stay, as the framework's public API, with a `null` charset read as UTF-8 and the caller's bytes left as they were.
- **`setSilently` refuses every list of scopes**, an empty one included, and the failure names the field: `RowsScope.rows holds scopes: change it with set, which the views follow`.
- **Each failure has one text**, of the form `<Scope>: event code N is bound twice` (`declared twice`, `is held by no field`); `Two places with the same name`, `The places have one root, and only one`, `Places of another tree`, `The place '<place>' is not of this application's tree`, and one text for a place's name; `This application takes no ciphered values`; `releasing <Presenter>` and `commitComputedState of <Presenter>` in the logs.
- **Defaults instead of abstracts:** `updateHistory` does nothing, the client storages are in memory, and a presenter publishes nothing unless it says so.
- **`ArrayUtils` goes; `fragment` is private**, written through `setFragment`; **`getLastPlace` is protected**: a host outside the application builds its address with `newIntent()`.
- `ReflectArrayCompat.set` stays, unused here: it is public API of the framework, for targets with no `java.lang.reflect.Array`.

## Consequences

- `OwnerSlotTest.aNavigationThatOffersNoSlot_failsNamingThePlace` checks the error for the login, the Home, the product, the cart and the receipt. A test that applies a presenter on its own offers it a slot, as a parent would.
- `DialogsTest`, `DeliveryTest`, `PresenterLifeTest`, `CubeIntentTest`, `QueryStringBuilderTest` and `QueryStringParserTest` cover the rest.
- The framework's TodoMVC screens take the same form for their slot, and their application no longer answers `null` for its storages.
