# 0075. A released presenter runs and asks nothing more, and a scope declares its rows and its silent events

- **Date:** 2026-12-23
- **Status:** Accepted (amends [0064](0064-the-application-holds-its-places-root-scope-and-dialogs.md), [0067](0067-a-remote-client-drops-what-the-server-released-and-keeps-one-history-entry-per-step.md) and [0069](0069-what-stays-apart-from-the-other-platform.md))

## Context

A comparison with the same framework on another platform found what a presenter and a scope still left to chance:

- **A load's failure with no `failed` went to the log only** ([0064](0064-the-application-holds-its-places-root-scope-and-dialogs.md)): a load that failed with nobody handling it passed with no alert, where an action's failure reaches `onActionFailure`.
- **An action kept in a field ran for a released presenter.** A released presenter's events ran nothing, but its `action(...)` went into the guard without checking, and republished the address.
- **A released presenter's dialog stayed on the screen** until the next accepted navigation, and its answer went nowhere.
- **A decoder of the form data that threw `IllegalStateException` or `UnsupportedOperationException`** was taken as the server's failure, where only deciphering is.
- **The address left an empty value out**, so a value set empty came back absent and one of spaces vanished; and a name repeated in the query kept only its first value.
- **Nothing declared that a prop holds rows.** The scope adopted the scopes it found in any collection, and the remote host chose `<name>ViewIds` by the field's generic type: two decisions taken apart.
- **An event's `silent` was set after it was made** (`.silent()`), on a mutable field.

## Decision

- **A load's failure is an action's.** `delivery(done)` takes its failure to `onActionFailure`, and by default to the alert of an unexpected error; with `failed` given, only it runs.
- **Nothing runs for a released presenter.** The guard of every action (`action`, `actionOf`…, an event, a load's answer, a dialog's answer) checks it in the turn of the actions: a released presenter runs nothing and republishes nothing.
- **A released presenter's dialogs go at once.** The application tells its listeners of each presenter it releases, by a navigation or by `release()` (`whenPresenterReleased`); `Dialogs` takes that presenter's dialogs away unanswered and shows the next one of another owner.
- **`alertUnexpectedError(log, message, error)`** is the application's one way to show an unexpected failure, with the logger of the code that caught it: a presenter's failure is logged under the presenter's class.
- **Only deciphering fails as the server's.** `FormParam.read` lets through the `IllegalStateException` and `UnsupportedOperationException` of a ciphered value; any other decoder's failure is the client's input (`ClientInputException`).
- **The address writes every value but `null`.** An empty value is written `a=` and reads back empty; one of spaces is percent-encoded as any other. A name repeated in the query keeps every value, in order.
- **A list of rows is declared.** `scopes()` makes a `ScopesProp<S>`, a list of scopes: only its rows belong to the application, and only it goes to a remote client as `<name>ViewIds` (the host and the view contract's generator read the field's type, `ScopesProp`). A plain prop (`prop`, `keptProp`) refuses a list of scopes, when it is made and each time it is set, with an `IllegalArgumentException` that names the field and the factory. A segment, a scope alone, stays in a plain prop.
- **An event is declared silent.** `silentEvent`, `silentEventOf`, `silentEventOf2` and `silentEventOf3` make an event a view fires without the user; the flag is final, given when the event is made.

## Consequences

- A load whose failure must not alert the user says so with its own `failed`.
- `Dialogs` and the application's release listeners are no longer a difference with the other platform ([0069](0069-what-stays-apart-from-the-other-platform.md)).
- A field that holds rows is typed `ScopesProp<RowScope>`; a `Prop<List<RowScope>>` fails as soon as it is given a row, and the view contract's generator refuses one.
- A value an application publishes empty now shows in the address.

## Alternatives considered

- **A `silent` argument on each factory** (`eventOf(code, param, true)`): left out again, as in [0067](0067-a-remote-client-drops-what-the-server-released-and-keeps-one-history-entry-per-step.md): a boolean reads as nothing. A factory of its own names what it marks and keeps the field final.
- **`scopes()` answering a plain `Prop<List<S>>`**, as the other platform's delegate does: the type would not tell the generator and the host which fields hold rows, so each would keep its own guess. A type of its own is the declaration both read.
