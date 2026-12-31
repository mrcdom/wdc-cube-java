# 0132. A field's mark goes beside it, and a form's checks run as one

- **Date:** 2026-12-29
- **Status:** Accepted (amended by [0156](0156-a-scope-carries-only-props-and-its-declarations-are-checked-once.md): the form comes from the presenter, `formChecks()`); amends [0126](0126-a-form-field-is-one-declaration-of-the-scope.md) (where a field's mark lives)

## Context

A form shows what is wrong next to each field. Every form wrote the same machinery around its fields ([0126](0126-a-form-field-is-one-declaration-of-the-scope.md)): a `Prop<Message> xxxError` beside each field; a `submitted` flag, so a required field left empty is marked only after the user tried to save while a wrong value is marked at once; a `dirty` flag the reactions set, for the dialog to ask before it closes; and a method that computed every field's mark into a list that another read by position, one index per field, which nothing checked.

A mark is a message of the application, not of the framework: the generator needs its type to write it in each client.

## Decision

A field that shows what is wrong with it is a **marked field**, and a form's checks run as one, in a **`FormChecks`**.

- **`MarkedField<T, M>`** (`framework.cube`) is a `FieldProp<T>` with its mark, `error`, a `Prop<M>` (`null` for nothing): `markedField(param, initial)` and `markedLiveField(code, param, initial)`, the type of the mark inferred from the declaration. The mark goes to the client as a prop of the scope named after the field, `"cpfError"`, typed by `M` in the view contract; the generator refuses a scope with another field of that name. A field with no mark stays a `FieldProp` and sends nothing more.
- **`FormChecks<M>`**, made by the presenter over its scope, takes each field's checks in order:
  - `atOnce(field, rule)` marks as soon as the value is wrong;
  - `onSubmit(field, rule)` only once the form was submitted;
  - a field's mark is the first of its checks that finds something.
- **When the checks run.** Each input that changes a checked field, or one it `tracks`, runs them after the field's reaction, so a check reads the value the reaction kept, and makes the form changed.
- **Its methods:**
  - `submit()` marks every field and answers whether nothing is wrong;
  - `valid()` answers it without marking;
  - `check()` marks again after the presenter set the fields;
  - `reset()` starts a new draft, neither submitted nor changed;
  - `markChanged()` marks a change outside the fields;
  - `changedIn(prop)` keeps `changed` in a prop the view reads.
- **Undo.** `submitted` and `changed` are props of the scope, so a failed navigation takes them back with the rest.

```java
// scope
public final MarkedField<String, Message> name = markedLiveField(1, FormParam.asString("name"), "");
public final MarkedField<String, Message> cpf = markedLiveField(2, FormParam.asString("cpf"), "");
public final FieldProp<Boolean> marketing = liveField(6, FormParam.of("marketing", Boolean.TRUE::equals), false);
public final Prop<Boolean> dirty = prop(false);

// presenter
private final FormChecks<Message> form = this.<Message>formChecks()
        .onSubmit(this.scope.name, Checks::required)
        .onSubmit(this.scope.cpf, Checks::required)
        .atOnce(this.scope.cpf, Cpf::check)
        .tracks(this.scope.marketing)
        .changedIn(this.scope.dirty);

private void onSave() {
    if (!this.form.submit()) {
        return;
    }
    ...
}
```

```tsx
<input value={scope.cpf ?? ""} onInput={(e) => send.cpf(e.currentTarget.value)} />
{scope.cpfError && <Msg message={scope.cpfError} />}
```

## Consequences

- No list of marks read by position: each mark is set on its field.
- A check is a function of the field's value. One that depends on another field reads it from the scope, and runs again on each input of a checked field.
- What the server refuses on a save still goes to the screen's `ErrorProp` ([0047](0047-the-error-a-scope-shows-is-one-prop.md)), or to a field's mark when the presenter knows which field it is.

## Alternatives considered

- **A mark on every field, typed by the application's message once in the generator's configuration**: no declaration would change, but the mark would be a `Prop<Object>`, any object could be set, a local view would cast what it reads, and every field would carry a mark it never uses.
- **Only the mark, with no `FormChecks`**: less API, and every form would still write its own submitted, changed and marking.
