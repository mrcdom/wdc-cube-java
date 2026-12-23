# 0069. What stays apart from the other platform

- **Date:** 2026-12-23
- **Status:** Accepted (amended by [0075](0075-a-released-presenter-runs-and-asks-nothing-and-a-scope-declares-its-rows.md))

## Context

The same framework runs on another platform, and the two keep one architecture: where they differ by a choice of solution, both take the better one. Some differences come from the platform or from the form of the language, and stay. They are written down here so that a later comparison does not take them for choices still open.

## Decision

These stay as they are:

- **Concurrency.** A prop changed during a navigation on a thread other than the navigation's is refused (`IllegalStateException` from the scope's journal); the turns of an application are a monitor and virtual threads, not coroutines.
- **Events.** An event binds itself, `scope.onXxx.bind(this::onXxx)`, and finds its presenter through the scope (`Scope.presenter()`); a method reference carries no presenter of its own.
- **Serialization.** A scope is written by reflection (`ScopeSerializer`), over its props and its structures; the generated contract describes what it writes.
- **Reconnection.** A reattached session sends every scope whole again (`RemoteViewImpl.resend`), with `activeViews`; nothing in the presenters is reset for it.
- **Dialogs.** `Dialogs` does not follow the release of presenters: when its turn comes, a dialog of a released presenter is passed over, and its answer goes nowhere.
- **Addresses.** The host signs an address and checks it (HMAC-SHA256, 16 bytes, Base62, with the host's key: `RemoteAppSecurity.signAddress`/`verifyAddress`); no client signs.
- **Technologies.** The views are per technology: React, Flutter, TeaVM, Codename One, SWT and Vaadin here.
- **The API's names.** An action runs with `run` (`app.actions().run(action)`); a structure's codec is its `CODEC`.

## Consequences

- A comparison of the two platforms leaves these out; any other difference is a choice to settle on both.
