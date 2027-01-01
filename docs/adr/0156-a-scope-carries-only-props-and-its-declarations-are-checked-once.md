# 0156. A scope carries only props, and its declarations are checked once

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0069](0069-what-the-platform-shapes-and-what-is-kept-on-purpose.md), [0130](0130-a-lists-page-is-counted-from-one-in-the-address-and-the-presenter.md) and [0132](0132-a-fields-mark-goes-beside-it-and-a-forms-checks-run-as-one.md); amended by [0162](0162-a-prop-is-declared-with-its-name.md); amended by [0167](0167-what-a-presenter-keeps-for-itself-is-its-own-state.md)

## Context

- **A scope's plain field went on the wire.** The serializer wrote every public field of a scope that was not an action, a `Prop` or not. A field the presenter changed without a prop went out only when something else redrew the scope, and the generated contract did not know it.
- **A form's checks outlived their presenter.** `new FormChecks(scope)` bound its reactions to the scope's fields. A presenter released while its scope lived on (a segment handed to another owner) left them running, and nothing refused a field of another scope.
- **A page in the address took what `Integer.parseInt` takes.** `+5` read as page 5, and a number past `int` as page 1.
- **A progress report that could not be scheduled stopped every report after it.** The report marked itself scheduled before handing its turn to the application; a refusal left the mark, so no later report was ever scheduled.
- **A field's declaration was checked only by the generator.** A field whose form name was not its own, or one made of a list of files or of a list's order, compiled and ran until a view wrote it.
- **Smaller points.** The application's listener lists were copied at every run; a failure to convert a client's value repeated its whole text; `CubeKeys.flipReplacing` called the application's flip past the keys' own; `TestHost` made its storages itself and its start and Back did not tell whether the navigation was accepted; a refused `setSilently` was an `IllegalStateException` while a refused `set` of a list of scopes was an `IllegalArgumentException`.

## Decision

- **Only props go on the wire.** `ScopeSerializer` writes a scope's props (`prop(name)`, `field(...)`, `scopes(name)`, `errorProp(name)` and the like) and nothing else. `GenerateViewContract` refuses a public data field of a scope that is no prop, naming it: what a scope shows its view is a prop.
- **A form's checks come from the presenter.** `formChecks()` on the presenter makes a `FormChecks<M>` over its own scope; the presenter's release takes its reactions off the fields. A field, a tracked prop or the `changedIn` prop of another scope is refused when declared.
- **A page is digits.** `getParameterAsPage` reads only a text of digits; anything else (a sign, a space, a letter, nothing) is page 1, and a number past `int` is `Integer.MAX_VALUE`, for the list to bring within its pages.
- **A report that could not be scheduled leaves the next one free.** A failure to hand the report its turn clears its mark and is thrown to the caller.
- **A scope's declarations are checked once, when it first belongs to an application:** its form names must not clash. A field holds a value: a list of files (`FormParam.files`/`file`), a list's order (`FormParam.asSort`) and a ciphered value are an event's values, refused when the field is made. That a field goes in the form data under its own name is the view contract's generator's check, at build time (`DeclaredEvents`). Nothing reads a scope by reflection at run time, on any host: a message names a prop by the name it was declared with (`CartScope.rows`, `CustomerScope.cpfError`; [ADR 0162](0162-a-prop-is-declared-with-its-name.md)).
- **Smaller points.**
  - The application's listener lists are `CopyOnWriteArrayList`s.
  - A failure to convert a client's value repeats at most 40 characters of its text.
  - `flipReplacing()` and `flipReplacing(upTo)` go through the keys' `flip()`.
  - `TestHost` takes the client's storages in a constructor of its own, and `startAt` and `back` answer whether the navigation was accepted.
  - A refused `set` or `setSilently` (a prop only the framework sets, or `setSilently` on one that holds scopes) is an `IllegalArgumentException`, as a list of scopes in a prop that does not hold them is.

## Consequences

- A scope's state is what its props hold, here and in every client.
- An application builds a form's checks with `this.<Message>formChecks()`, not `new FormChecks<Message>(this.scope)`.
- A scope declared wrong fails when its presenter is made, not when a view first writes it.
- [0069](0069-what-the-platform-shapes-and-what-is-kept-on-purpose.md)'s refused `setSilently` is an `IllegalArgumentException`; [0130](0130-a-lists-page-is-counted-from-one-in-the-address-and-the-presenter.md)'s address reads digits only; [0132](0132-a-fields-mark-goes-beside-it-and-a-forms-checks-run-as-one.md)'s form comes from the presenter.
