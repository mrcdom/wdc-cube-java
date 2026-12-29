# 0127. A field's writer keeps the view's state of the field

- **Date:** 2026-12-29
- **Status:** Accepted; amends [0126](0126-a-form-field-is-one-declaration-of-the-scope.md); amended by [0131](0131-a-day-a-moment-and-a-time-are-iso-text-typed-in-every-client.md)

## Context

A form field's writer ([0126](0126-a-form-field-is-one-declaration-of-the-scope.md)) only kept the value in the view's form data. The view's state of its scope stayed at the last value the host sent, so while the user typed, `scope.street` in the view was not what the field showed.

Two things followed. Every view kept a text of its own for the field, set on each keystroke and reset from the scope. And a value the presenter wrote back that equalled the view's stale state did not reach it. The host compared it with what was typed and sent it, but the client merged it into a state that held it already, saw no change, and drew nothing. A postal code cut to 8 digits was cut the first time and not after; a draft cleared to `""` after a save stayed in the editor.

## Decision

**A field's writer keeps the view's state of the field with the value it sends:** the view's scope holds what the user typed, as the host does ([0126](0126-a-form-field-is-one-declaration-of-the-scope.md): what was typed is held without a redraw). The host and the view then agree on the field's value at every keystroke, and a value the presenter writes back that differs from what was typed is a change the view draws.

- **A field has one name: its own.** Its form data name is the name of the scope's field that holds it, `field(FormParam.asString("street"), "")` on the field `street`, and the view's state holds it under the same name. The prefix `p.` names an event's parameters only, so a field and a parameter never meet; the generator refuses a field whose form data name is not its own.
- **The writers.** TypeScript: `bridge.setField(vsid, "street", value)`, in the React and Solid bridges over the coordinator. Dart: `view.setField('street', value)`. Java: `sink.state("street", value)` next to the form data, a method of `ViewContract.EventSink` each Java client implements once. While the page is not connected none is kept, as no form data is ([0121](0121-a-page-takes-no-event-while-its-connection-is-down.md)).
- **The reactive clients draw again; the Java ones do not.** The TypeScript bridges and Flutter draw the view again on its own keystroke. React needs it for a controlled `value={scope.street}`, Solid reconciles the same text and keeps the caret, and a Flutter controller that holds the text already does not change. The Java clients (TeaVM's remote shell, Codename One, SWT, the probe) only hold the value in their copy of the scope. Their views write a component only when the scope arrives, and the keystroke is already in the component.
- **A view binds the field directly:** `value={scope.street}` and `onInput={(e) => send.street(e.currentTarget.value)}`, with no state of its own.
- **A field holds a text, a number, a boolean or an enum.** For those the value the writer sends is the value the state carries: a string, a number, the enum's wire name. The generator refuses a `FieldProp` of any other type, naming the field; a list or a structure stays an event's value.

## Consequences

- The text each view kept for a field goes; the pet shop removes its helper and binds its fields directly.
- A value the presenter writes back always reaches the view when it differs from what the view shows.
- A view that shows a field draws again on each keystroke in the reactive clients; the value it draws is the one it shows.

## Alternatives considered

- **Every type, converted to the state's shape** by each emitter (sort terms to objects, a structure to its JSON). More generated code in three languages, for fields nobody types.
- **Every client draws again**, the Java ones too. Their non-reactive views would redraw on every keystroke, and each would have to keep the caret.
- **The host sends a value written back whatever the view holds**, with a mark that it must be applied. The view's state would still not be what the user typed, and every view would still keep its own text.
