# 0045. A remote event is a final field of the scope, and the presenter binds it

- **Date:** 2026-12-18
- **Status:** Accepted; supersedes the `@Event` annotation of [0043](0043-the-scope-declares-its-remote-contract.md) and amends [0004](0004-actions-are-guarded-scope-fields.md) (amended by [0080](0080-a-scope-dispatches-its-events-and-only-who-publishes-the-address-writes-it.md)); amended by [0169](0169-an-action-inside-a-navigation-publishes-no-address.md)

## Context

Since [0043](0043-the-scope-declares-its-remote-contract.md), the scope declared each event a remote client fires with an annotation on the action field (`@Event(value = 1, params = "p.purchaseId")`), and the clients' constants were generated from it. The presenter still bound the action with the same code and names (`actionOf(purchases, 1, FormParam.asLong("p.purchaseId"), this::openReceipt)`), and the framework checked that both said the same: the contract was written twice in the server, once to declare it and once to repeat it, and the repetition existed only to be checked.

## Decision

**The scope declares an event as the value of a final field**, with its code and the values it reads from the form data, each with its name and how it decodes:

```java
public final EventOf<Long> onOpenReceipt = eventOf(1, FormParam.asLong("p.purchaseId"));
public final Event onExit = event(1);
public final EventOf2<String, String> onEnter = eventOf2(1, FormParam.asString("p.userName"),
        FormParam.ciphered("p.password"));
```

**The presenter binds the event to what it does**, once: `scope.onOpenReceipt.bind(this::onOpenReceipt)`. There is no code and no name in the presenter. Binding twice fails.

**The event guards itself.** It runs in a turn of the actions of the application its scope belongs to, found up the scope's owners when it runs (a row or a segment may be bound before it is set into a prop): a failure the body did not handle goes to `alertUnexpectedError`, and the address is republished at the end, as an action bound with `action(...)` is guarded ([0004](0004-actions-are-guarded-scope-fields.md)). For the view it is an action as any other: `Event` is an `Action`, `EventOf` an `ActionOf`, `EventOf2` an `ActionOf2`, `EventOf3` an `ActionOf3` (one, two or three values: `eventOf`, `eventOf2`, `eventOf3`).

**The scope keeps its events by code**, and its skeleton (`Scope.skeleton(CLASS_ID)`) dispatches each one to the event with its code, reading the values from the form data. No reflection runs to dispatch. A code the scope does not declare, an event no presenter bound, a value that does not decode: the client's mistake (`ClientInputException`).

**A value the client ciphers** (the login's password) is declared `FormParam.ciphered(name)`, and the application deciphers it with the key of the connection (`CubeApplication.decipherClientValue`, which only a remote host implements). The views that run in the process hand the action the plain value, and nothing deciphers it.

**The clients' side is generated as before** (`GenerateViewContract`): `DeclaredEvents` makes each scope with no arguments and reads which final field holds each event it declared. A field holding an event that is not final, or an event no field holds, fails the generation.

## Consequences

- The scope is the only place the server writes an event's code and names, next to the field the view runs; the presenter reads like one that runs only in the process.
- The views do not change: they run the action through the field, as before.
- An event cannot be rebound and its field cannot be reassigned.
- The dispatch needs no annotations and no reflection: it works the same in a build that keeps no annotations (TeaVM).
- The guard of an event is the application's, not the presenter's: a presenter cannot handle the unexpected failures of its events in its own way (none did).

## Alternatives considered

- **Keep the `@Event` annotation and dispatch to the field by reflection**, with the presenter binding the field as any action: one place too, but the dispatch reads fields and their generic types by reflection, and the declaration and the object the view runs stay two things.
- **Bind through the presenter** (`bind(scope.onOpenReceipt, this::onOpenReceipt)`): keeps the guard in the presenter, but the binding reads backwards from the field it binds.
