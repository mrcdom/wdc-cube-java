# 0080. A scope dispatches its events, and only who publishes the address writes it

- **Date:** 2026-12-24
- **Status:** Accepted (amends [0045](0045-a-remote-event-is-a-final-field-of-the-scope.md)); the sync the presenter bound (`Scope.onSync`) is superseded by [0126](0126-a-form-field-is-one-declaration-of-the-scope.md): `Scope.sync` applies the scope's form fields

## Context

A review of 2026-12-24 found the core still saying more than it does, or less:

- **A scope's events were reached through a skeleton** (`Scope.skeleton(classId)`, a `CubeSkeleton` with `classId()`, `submit(code, count, formData)` and `syncScope(formData)`): an object made for each remote view only to forward two calls to the scope, carrying a class id the view already has and a count nobody read.
- **Anyone could write the application's address** (`CubeApplication.setFragment` was public), and the remote host kept the address it published in the application, where any code could change it under the host.
- **The navigation was public** (`CubeNavigation`), though only the application makes and runs one.
- **A typed reader of a repeated name** (`getParameterAsLong` and the others) read the array's `toString` (`[Ljava.lang.String;@…`), and the numeric ones failed; the javadoc promised the first value.
- **A ciphered value sent before the connection agreed a key** failed as the server's mistake (an `IllegalStateException` passed through), though it is what the client sent.
- **Extras without a caller:** the presenter's `changed()`, beside the scope's; `CubePlace.getChildren()`; `QueryStringBuilder.appendValue`, public beside `append`.
- **The failure texts** said the same thing in different shapes (`eventCode(3) not declared by FormScope`, `submitting event`, `syncing a view`).

## Decision

- **The scope dispatches its events.** `Scope.dispatch(eventCode, formData)` runs the event the scope declares with that code, and `Scope.sync(formData)` runs what the presenter bound with `onSync`. `CubeSkeleton` and `Scope.skeleton` are gone; the remote view calls the scope.
- **Only who publishes the address writes it.** `setFragment` is protected. The remote host keeps the address it signed in a field of its own, and every message reads it there.
- **`CubeNavigation` is package-private**, its constructor and methods too.
- **A repeated name is read by its first value** in every `getParameterAs*`; an empty array reads the default.
- **A ciphered value with no key is the client's mistake** (`ClientInputException`). The server's are a ciphered value read with no application (`IllegalStateException`, checked before decoding) and one sent to an application with no remote client (`UnsupportedOperationException`).
- **The extras leave:** `AbstractPresenter.changed()` (the scope's `changed()` stays), `CubePlace.getChildren()`, the public `appendValue`.
- **One shape for the failure texts:** `"<Scope>: event code <n> is not declared"`, `"<Scope>: event code <n> is not bound"`; the host's alert says `"During the event <event>"` and `"During the form data of <view>"`.
- The Store's `RootScope` declares `content`, `dialog`, `errorMessage`, `errorSeq`, in that order.

## Consequences

- A remote view holds its scope and nothing beside it to reach the events.
- A test that needs to know whether a frame is the navigation's names its class by text.
- An application that wrote the address from outside must do it in a subclass.

## Alternatives considered

- **Keeping the skeleton as the remote view's port:** it forwarded each call and added nothing a remote view could not read from the scope.
