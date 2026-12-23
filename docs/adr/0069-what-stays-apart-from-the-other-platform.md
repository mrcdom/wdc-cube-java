# 0069. What stays apart from the other platform

- **Date:** 2026-12-23
- **Status:** Accepted (amended by [0075](0075-a-released-presenter-runs-and-asks-nothing-and-a-scope-declares-its-rows.md))

## Context

The same framework runs on another platform, and the two keep one architecture: where they differ by a choice of solution, both take the better one. Some differences come from the platform or from the form of the language, and a few were weighed and kept on purpose. They are written down here so that a later comparison does not take them for choices still open.

The comparison of 2026-12-23 also found differences that are neither: there, both sides take one form, and they are not listed here (a released presenter's dialogs leave at once, [0075](0075-a-released-presenter-runs-and-asks-nothing-and-a-scope-declares-its-rows.md)).

## Decision

### Forced by the platform or by the form of the language

- **The turn of the actions.** An application's turn is a monitor on virtual threads (`CubeApplication.runAction`), and an action blocks its thread; the other platform's is a coroutine mutex and a suspending action. Both turns are reentrant; `tryRunAction` lets the thread that holds the turn in, where the other platform's, which does not suspend and cannot read its coroutine's mark, refuses a call made inside the turn.
- **A field changed off the navigation's thread** is refused (`IllegalStateException` from the scope's journal); the other platform's common code has no thread identity and records it with a compare-and-set.
- **Events.** An event binds itself, `scope.onXxx.bind(this::onXxx)`, and finds its presenter through the scope (`Scope.presenter()`): a method reference carries no presenter of its own. An event is silent when it is declared so (`silentEvent`, `silentEventOf`).
- **Serialization.** A scope is written by reflection (`ScopeSerializer`), over its props and its structures; the generated contract describes what it writes.
- **A scope's error** is an `ErrorProp`; **a place** is a class, `CubePlace`; **a structure's codec** is its `static final CODEC`.
- **The API.** An implementation blocks its virtual thread; one that writes in transactions of its own is marked (`ApiImpl.OwnTransactions`), and a contract with no session calls `markPublic()`.
- **What the Store keeps between runs.** `Subject` is `Serializable`.
- **Addresses.** The host signs an address and checks it (HMAC-SHA256, 16 bytes, Base62, with the host's key: `RemoteAppSecurity.signAddress`/`verifyAddress`); no client of this repository runs presenters of its own, so none signs.
- **Technologies.** The views are per technology: React, Flutter, TeaVM, Codename One, SWT and Vaadin here.

### Kept on purpose

- **Reconnection.** A message that cannot go, and a reattached session, send every scope whole again (`RemoteViewImpl.resend`, `resetForReconnect`), with `activeViews`; the other platform puts back only the views the message took. In both, the views arrive whole in the next message, and nothing in the presenters is reset for it.
- **The handshake takes the write lock.** The flush never takes the message lock, so the handshake's answer is written under the connection's write lock; the other platform's flush takes the message lock outside a message's events, and its handshake needs no write lock. Each side's handshake is safe for its own flush.
- **History of the schema.** The Store's migrations are fewer, over a baseline; the other platform's are every step it went through. Both reach the same schema.
- **The texts.** The catalog's `common.json` is equal on both sides; each side has its own files beside it for what only its views show.

## Consequences

- A comparison of the two platforms leaves these out; any other difference is a choice to settle on both.
