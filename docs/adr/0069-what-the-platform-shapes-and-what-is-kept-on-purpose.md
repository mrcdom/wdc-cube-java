# 0069. What the platform shapes, and what is kept on purpose

- **Date:** 2026-12-23
- **Status:** Accepted (amended by [0075](0075-a-released-presenter-runs-and-asks-nothing-and-a-scope-declares-its-rows.md) and [0084](0084-a-presenters-slot-is-required-and-the-core-holds-at-its-edges.md)); its point on `@FormField` is superseded by [0126](0126-a-form-field-is-one-declaration-of-the-scope.md): what the user types is a `FieldProp`; its points on the API and the image cache by [0152](0152-a-write-that-keeps-its-own-transactions-is-said-at-its-registration.md)

## Context

Where a choice of solution is open, the framework takes the better one ([0063](0063-one-name-per-concept.md) did it for the names). Some of its forms come from the platform or from the form of the language, and a few were weighed and kept on purpose. This record writes them down, so that a later review does not take them for choices still open.

The review of 2026-12-23 also settled points that are neither, and they are not listed here (a released presenter's dialogs leave at once, [0075](0075-a-released-presenter-runs-and-asks-nothing-and-a-scope-declares-its-rows.md)).

## Decision

### Forced by the platform or by the form of the language

- **The turn of the actions.** An application's turn is a monitor on virtual threads (`CubeApplication.runAction`), and an action blocks its thread. The turn is reentrant, and `tryRunAction` lets the thread that holds it in.
- **A field changed off the navigation's thread** is refused (`IllegalStateException` from the scope's journal): a thread has an identity, and the journal knows the navigation's.
- **Events.** An event binds itself, `scope.onXxx.bind(this::onXxx)`, and finds its presenter through the scope (`Scope.presenter()`): a method reference carries no presenter of its own. An event is silent when it is declared so (`silentEvent`, `silentEventOf`).
- **Serialization.** A scope is written by reflection (`ScopeSerializer`), over its props and its structures; the generated contract describes what it writes.
- **A scope's error** is an `ErrorProp`; **a place** is a class, `CubePlace`; **a structure's codec** is its `static final CODEC`.
- **The intent.** A name given more than once keeps its values in a `String[]`, read by its first value. `setParameter` has an overload per type, so a value goes in as what it is.
- **A navigation asked while one is committing** waits as a `deferredNavigation`, run once the commit ends.
- **A delivery's answer** runs where the application changes its screen, `dispatch(Runnable)`: at once by default, on the UI thread or under the UI lock of a host that has one (SWT, Vaadin).
- **What a remote client writes back for the sync** is a prop marked `@FormField`.
- **A field's own operations** are on the field: `touch()` and `setSilently(...)` are methods of its `Prop`.
- **A Java client of the remote protocol** reads a scope's error with `ScopeError.fromWire`.
- **The API.** An implementation blocks its virtual thread; one that writes in transactions of its own is registered so (`registerOwnTransactions`), and a contract with no session calls `markPublic()`.
- **What the Store keeps between runs.** `Subject` is `Serializable`.
- **Addresses.** The host signs an address and checks it (HMAC-SHA256, 16 bytes, Base62, with the host's key: `RemoteAppSecurity.signAddress`/`verifyAddress`); no client of this repository runs presenters of its own, so none signs.
- **A refused `setSilently`** (a field that holds scopes) is an `IllegalStateException`: the field is in a state that does not take the call, whatever the value.
- **Waiting for the user** is `app.await(answer)`: an action ends, and the answer runs as an action of its own; nothing blocks for it.
- **A scope finds its presenter** through the field the presenter's constructor sets on it (`Scope.presenter()`), once; the props are classes of their own (`Prop`, `ScopesProp`, `ErrorProp`), where a sealed hierarchy would say the same.
- **Overloads instead of default arguments**: a method that takes a value or not has two forms (`delivery(done)`, `delivery(done, failed)`).
- **The configuration** is `application.toml`, with `application.local.toml` beside it for the machine's own overrides; the backend's is not versioned, but made from `application.example.toml`, which holds no secret and turns no development setting on.
- **The columns of `EN_USER_SESSION`** are in the order the table grew in.
- **Technologies.** The views are per technology: React, Flutter, TeaVM, Codename One, SWT and Vaadin here.

### Kept on purpose

- **Reconnection.** A message that cannot go, and a reattached session, send every scope whole again (`RemoteViewImpl.resend`, `resetForReconnect`), with `activeViews`, rather than putting back only the views the message took: the views arrive whole in the next message, and nothing in the presenters is reset for it.
- **The handshake takes the write lock.** The flush never takes the message lock, so the handshake's answer is written under the connection's write lock, which keeps a flush from writing between its parts.
- **History of the schema.** The Store's migrations are few, over a baseline, rather than every step the schema went through.
- **The framework's public API stays when this repository does not call it** ([0088](0088-a-release-settles-every-delivery-and-the-core-keeps-its-public-api.md)): it is published, and its users are outside.
- **`Origin: null` under the policy `*`** is answered with `Access-Control-Allow-Origin: *`, as any other origin is: the policy allows every origin.
- **The texts.** The catalog's `common.json` holds the texts every view shows; the files beside it hold what only some views show.

## Consequences

- A later review leaves these out; any other point is a choice still to settle.
