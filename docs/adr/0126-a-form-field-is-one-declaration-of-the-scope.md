# 0126. A form field is one declaration of the scope

- **Date:** 2026-12-29
- **Status:** Accepted; supersedes the point of [0069](0069-what-the-platform-shapes-and-what-is-kept-on-purpose.md) on what a remote client writes back (`@FormField`), and the sync of [0080](0080-a-scope-dispatches-its-events-and-only-who-publishes-the-address-writes-it.md) that the presenter bound (`Scope.onSync`); amended by [0127](0127-a-fields-writer-keeps-the-views-state-of-the-field.md): a field's writer keeps the view's state of the field, which holds a text, a number, a boolean or an enum; amended by [0132](0132-a-fields-mark-goes-beside-it-and-a-forms-checks-run-as-one.md): a field's mark is the field's own, `MarkedField`, beside it on the wire as `"<field>Error"`, and a form's checks run in a `FormChecks`; amended by [0143](0143-a-views-form-is-taken-whole-and-a-page-down-keeps-nothing-of-before.md): a view's form data is taken whole or not at all, and a name no field or event reads is refused

## Context

What the user types reached a scope in one of two ways, and neither was enough.

- **A prop marked `@FormField`**, which the client wrote in the form data under the field's name, and a sync the presenter bound with `scope.onSync(formData -> ...)`, which the host ran before the events of a message. Its client side went when the generated contract became one emitter per event ([0051](0051-the-generated-contract-sends-the-events-and-types-the-state.md)): no view could write one through the contract, and what was left in the core (`@FormField`, `onSync`) had no reachable use. It also held a value only until the next event: a presenter could not follow the typing (a Save to enable, a total to compute).
- **A silent event per field**, `silentEventOf(2, FormParam.asString("p.street"))` next to the prop, bound to a method that writes the prop back. A pet shop's forms have fifty of them: two declarations per field, a method each, and a message per keystroke, even for a field read only when the form is saved.

What a field needs, measured over those fifty: most react at once (a postal code looks the address up, a species reloads its breeds); the others normalize what was typed and mark the form dirty, at once too; a few matter only when the form is saved.

## Decision

**A form field is one declaration of the scope, a `FieldProp<T>`: the value, its form data name and decoding (a `FormParam`), and when a change reaches the host.**

```java
public final FieldProp<String> street = field(FormParam.asString("street"), "");   // with the next event
public final FieldProp<String> cep = liveField(5, FormParam.asString("cep"), "");  // at once
```

- **`field(param, initial)` goes with the page's next event**, of any of its views: the view keeps the value in its form data and nothing goes on its own; the host applies it (`Scope.sync`) before it runs the events of that message. For what matters only when the form is used.
- **`liveField(code, param, initial)` goes at once**, as an event its view fires without the user, with that code and the value. On the wire it is a silent event ([0075](0075-a-released-presenter-runs-and-asks-nothing-and-a-scope-declares-its-rows.md)), so nothing of the protocol changes: the page does not show itself busy, an event sent while the connection is down is refused ([0121](0121-a-page-takes-no-event-while-its-connection-is-down.md)), the code is unique in the scope. The code is explicit, as every event's is.
- **The presenter binds a reaction only where it has one**, once, by method reference named like the field: `scope.cep.onInput(this::onCep)`. It runs as an action of the presenter the scope belongs to (guarded, a failure to its `onActionFailure`, the address published after), and only when the value changed. A field without one only holds the value, for the presenter to read when it needs it. A released presenter lets go of its reactions, as of its events; a live field's event stays bound to the field.
- **What the user typed is held without a redraw** (the view shows it already), outside any navigation's journal. What the presenter writes afterwards (`set`, a value normalized as it was typed) goes out as any prop's change, and a value equal to what the user typed does not go out.
- **A local view writes with `field.input(value)`**; a remote one through its generated emitter, which has a writer per field named by the field: `send.street(value)` in TypeScript, `send.street(value)` in Dart, `emitter.street(value)` in the Java clients. A kept field's writer only sets the form data (`setFormField`; in Java `EventSink.keep(form)`, which each Java client implements once); a live field's also submits its code silently.
- **A ciphered value is no field.** The field's value is part of its scope, which goes to the client whole the first time and after a reconnection; a secret (a password) goes as the value of the event that uses it. `field(FormParam.ciphered(...))` fails when the scope is made.
- **What was orphaned becomes this or goes.** `@FormField` and `Scope.onSync` go. `Scope.sync(formData)` stays, as the application of the kept fields the form data holds, and `RemoteViewImpl.syncClientToServer` calls it as before. The bridges' `setFormField` stays, as what the writers call. `DeclaredEvents.fieldsOf(scopeClass)` gives the generator the fields; a live field's event is not among the events.

## Consequences

- A field is one line in the scope and, where it reacts, one `onInput` and its method; the pet shop's fifty silent events become fifty fields, and those read only on save stop sending a message per keystroke.
- The view never names a form data field: it calls the writer, as it sends an event.
- `silentEventOf` stays, for what a view measures (the Home's capacity).
- A normalized value written back while the user goes on typing can arrive after a newer keystroke and replace it; a field that normalizes is a live one, so the window is one round trip, as with a silent event.

## Alternatives considered

- **A live field without a code**, whose writer sends a message with only form data. One number less per field, but a new kind of message for the six clients and the host, with its coalescing and order next to the events to define; the silent event already is that message.
- **Removing the sync**, every field live. Simpler, but a field read only on save would cost a message per keystroke.
- **A reaction on every write**, the same value included: typing a letter and erasing it would run it twice for nothing.
