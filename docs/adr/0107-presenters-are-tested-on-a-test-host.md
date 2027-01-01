# 0107. Presenters are tested on a test host

- **Date:** 2026-12-26
- **Status:** Accepted; amended by [0128](0128-the-actions-a-presentation-runs-in-its-process-run-at-its-clock.md); amended by [0167](0167-what-a-presenter-keeps-for-itself-is-its-own-state.md)

## Context

The Store tests its presenters on an application of its own test code, `StoreApplicationMock`:

- a view mock per scope class, made the first time a test asks for it;
- the calls off the turn of the actions run at once, or held for the test to run (ADR 0104);
- the dialog on screen answered or closed;
- storages in memory, and a history that keeps nothing.

Another application would write the same, and the history it publishes, with its replacements (ADR 0102), could not be tested at all.

## Decision

**`framework-cube-test`, for an application's test scope, is the client of an application under test: a `ClientHost` (ADR 0106) the test application installs.**

1. **`TestHost`**:
   - the calls off the turn run at once, on the caller's thread; after `hold()` they wait, in the order they came, for the test (`runHeld`, `runHeldOffTurn`, `runAllHeld`). A delivery's reports go off the turn too, so they are held and run the same way;
   - the history: `startAt(address)` is the first entry and goes there, `back()` is the browser's Back, and each address the application publishes is recorded;
   - storages in memory; the client's address the test sets; values taken as they are sent;
   - the clock fixed at `TestHost.NOW` and the client's locale `en-US`, UTC (ADR 0101); a test sets others on the application.
2. **`TestHistory`** keeps the entries as a browser does: an address that is the current one is no change, one that replaces goes back to the entry before when it is that address, and any other is a new entry. Each change is `PUSH`, `REPLACE` or `BACK`.
3. **`TestViews`**: the view of each scope, by its class, weak on the scope.
4. **`TestDialogs`**: the confirmation or the alert on screen, answered or closed; another dialog, or none, fails the test.

**A file kept on the application is read there, with a host or without one.** A local view and a test keep the file the user chose with `keepClientFile`; a host only reads the others. A remote application keeps none, so nothing changes for it.

The module takes no test library: a failure is an `AssertionError`.

The Store's mock runs on it: its views, its held calls, its dialogs and its storages are the module's; what is left is the Store's views and helpers.

## Consequences

- An application tests its presenters by extending its application with a `TestHost` installed, without a mock application of its own.
- The Store's presentation tests run with a fixed clock and locale, as any test application does.
