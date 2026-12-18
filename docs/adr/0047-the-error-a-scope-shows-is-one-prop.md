# 0047. The error a scope shows is one prop: its code and its message together

- **Date:** 2026-12-18
- **Status:** Accepted

## Context

A screen that tells the user what went wrong kept it in two props: `errorCode` (a `Prop<Integer>`, 0 for none) and `errorMessage` (a `Prop<Message>`). Every presenter set both, one after the other, and cleared both; every view and every client read both; a change of one without the other was a bug nobody could see from the types (a code with no message, a message with the code of the error before). Every application built on the cube needs the same pair.

## Decision

**The error is one value, in one prop.** `framework.cube` has `ScopeError<M>`, a record of the `code` and the `message`, with the message of the application's own type (the store's `Message`: a catalog key and its arguments), and `ErrorProp<M>`, a `Prop<ScopeError<M>>` the scope makes with `errorProp()`:

```java
public final ErrorProp<Message> error = errorProp();         // in the scope

this.scope.error.set(1, Messages.errorCartUnavailable());   // in the presenter
this.scope.error.clear();
```

No error is `null`: there is no code 0. `isSet()`, `code()` (0 when there is none) and `message()` read it. It is a prop like any other: it asks for the redraw only when the error changes, a failed navigation gives it back, a view that consumes it while drawing writes it with `setSilently(null)`. A remote client gets it as `"error": {"code": 1, "message": {"key", "args"}}`, or `null`; `ScopeError.fromWire` reads it in the Java clients.

`Prop` stops being final so that `ErrorProp` can extend it; its constructor stays package-private, so only the framework does.

The root's unexpected-error toast (`RootScope.errorMessage` with its counter `errorSeq`) is a notice of another kind and keeps its props.

## Consequences

- A presenter cannot set a code without its message, nor clear one and leave the other.
- The views read one field; the clients' wire changes from two fields to one.
- Any application gets the pattern from the framework instead of writing the pair again.
