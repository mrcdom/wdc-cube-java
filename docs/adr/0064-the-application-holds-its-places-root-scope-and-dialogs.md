# 0064. The application holds its places, its root scope and its dialogs; a released presenter lets its events go

- **Date:** 2026-12-23
- **Status:** Accepted (amended by [0075](0075-a-released-presenter-runs-and-asks-nothing-and-a-scope-declares-its-rows.md) and [0079](0079-the-application-keeps-the-sessions-cycle-and-the-seed-writes-where-it-was-sent.md))

## Context

A `CubePlace` registered itself, in one map for the whole JVM, when it was made. Its id was its level times 1000 plus its order, counted by a static counter, so two trees in the same JVM shared the counter and a level with a thousand places ran into the next one. An application found a place by name in that map: a place whose keys class had not been loaded yet was not found, and the address fell back to the root.

The Store's root scope and its `Dialogs` were made by the `RootPresenter`. Before the first navigation was accepted there was no root presenter, so an unexpected error had no screen to reach; and a first navigation that failed left behind a `Dialogs` bound to a presenter that no longer existed.

A released presenter kept what it had bound to its scope's events. A scope that outlives its presenter (the root's) could not be bound again by the next one, and an event queued behind the navigation that released a presenter still ran for it.

## Decision

- **The application is given its places.** `CubeApplication(List<CubePlace> places)` refuses, when it is made, a place not resolved, two places with the same name, no root or more than one, and a place of another tree. `placeOf(name)` finds a place among them (the root for a name it does not know), and `flip(place, intent)` refuses a place of another tree. A place's id comes from one counter in the order the places are made, so a place always has a greater id than its ancestors; there is no global map by name.
- **The root scope and the dialogs belong to the application.** `StoreApplication` makes the `RootScope` and its one `Dialogs`; the `RootPresenter` is made with the application's scope. `alertUnexpectedError` and `expireSession` are the application's, and reach the screen with no root presenter.
- **A released presenter lets its events go.** `markReleased` unbinds the events of its own scope, so a scope the application keeps is bound by the next presenter made with it. The events of its segments and rows go with it: run in a turn of the actions for a released presenter, they run nothing. An event reads its body once, from a `volatile` field.
- **An event's failures.** An event no presenter bound is logged without the values the client sent (a password among them). A ciphered value read with no application is the server's failure (`IllegalStateException`), not the client's; a decoder that fails otherwise is the client's (`ClientInputException`).
- **`release()` swaps the map of presenters at once**, then releases the old ones in reverse order of their places' ids, as a navigation's commit does.
- **`delivery(done)`**, without a `failed`, for a load whose failure only needs to go to the log.

## Consequences

- Every application lists its places once (`StoreApplication.PLACES`, a test app's own list); an application with none has no root place, and asking for it is an error.
- Two applications with trees of their own share nothing but the id counter, and a place's name is unique only in its tree.
- What the `RootPresenter` did for the whole application (the alert, the session that ends, the dialogs) is reached through the application.
