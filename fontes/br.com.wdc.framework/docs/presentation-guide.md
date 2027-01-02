# The presentation layer, feature by feature

One recipe per thing a screen does. You already did the [tutorial](tutorial.md): you know what a place, its keys, a scope, a presenter and an action are. This guide shows how to do each specific thing with them.

## How to read this

- Each section starts with **when you need it**, then a **minimal example**, then the **rules** that must hold, then **where to read more**.
- The examples come from the WDC Store's presentation module (`fontes/br.com.wdc.store/br.com.wdc.store.presentation`). When the Store has no case of its own, the example is on an imaginary application and says so.
- The classes named without a module are in `framework.cube` (`br.com.wdc.framework.cube`). `Message` and `Messages` are the Store's (`br.com.wdc.store.i18n`): your application generates its own.
- The rules are short on purpose. Why each one exists is in the ADR the section links.

## Contents

1. [Scope and props](#1-scope-and-props)
2. [Events](#2-events)
3. [The turn of the actions](#3-the-turn-of-the-actions)
4. [Navigation and history](#4-navigation-and-history)
5. [Guards](#5-guards)
6. [Composition: slots, segments and child presenters](#6-composition-slots-segments-and-child-presenters)
7. [A failed navigation is undone](#7-a-failed-navigation-is-undone)
8. [Loads off the turn](#8-loads-off-the-turn)
9. [Dialogs](#9-dialogs)
10. [Files](#10-files)
11. [The client's language, time zone and clock](#11-the-clients-language-time-zone-and-clock)
12. [Texts and messages](#12-texts-and-messages)
13. [The session cycle](#13-the-session-cycle)

---

## 1. Scope and props

**When:** always. The scope is everything a screen shows; each value the view reads is a prop.

```java
public class CartScope extends Scope {

    public static final String CLASS_ID = "7eb485e5f843";

    public static class CartItemScope extends Scope {

        public static final String CLASS_ID = "c8a1f0e2b7d4";

        public final Prop<Long> id = prop("id");
        public final Prop<String> name = prop("name");
        public final Prop<Integer> quantity = prop("quantity", 0);
    }

    public final ScopesProp<CartItemScope> rows = scopes("rows");
    public final Prop<Double> total = prop("total", 0.0);
    public final ErrorProp<Message> error = errorProp("error");
}
```

### Which way to change a prop

| You want to | Use | What happens |
|---|---|---|
| Show a new value | `prop.set(value)` | Redraws only when the value is not `equals` to the old one |
| Show the same value again (a message repeated) | `prop.touch()` | Redraws that prop; remotely, that field alone goes out |
| What the user types | a `FieldProp` (`field(...)`, `liveField(...)`) | Held with no redraw and no journal; `onInput` reacts to a change |
| Consume a one-time message while drawing | `prop.setSilently(value)` | No redraw, no journal; a failed navigation leaves it |
| Redraw what no prop holds | `scope.changed()` | The whole scope goes out again |
| Tell the user something a failed navigation must not take back | a `keptProp(name, initial)` | Set as any prop, never undone |
| Keep something no view reads (the tabs made, the record as it came) | `state(name, initial)`, in the presenter | Undone as any prop; drawn nowhere, sent to no client |
| Show an error | `error.set(code, message)` / `error.clear()` | One prop holds code and message together |
| Show a list of row scopes | `ScopesProp` from `scopes()` | Rows adopted by the scope; remotely `"<field>ViewIds"` |

The error a screen shows, from `LoginPresenter`:

```java
private void alertSessionExpired() {
    scope.error.set(9, Messages.errorSigninSessionEnded());
}
```

The view reads `error.isSet()`, `error.code()` (0 when none) and `error.message()` (`null` when none).

### Rules

- **Do not call `scope.changed()` after `set`.** `set` already asks for the redraw; `changed()` sends the whole scope again for nothing.
- **A structure a prop holds is equal by value.** Give it `equals` and `hashCode` (`ProductInfo` does). A list loaded again with the same data is then no change, and nothing goes out. `ScopeStructEqualityTest` checks the Store's.
- **A collection set into a prop is kept as an unmodifiable copy.** Build a new list and `set` it; changing it in place fails.
- **A list of scopes goes in `scopes()`, never in a plain `prop`.** A plain prop refuses it. `setSilently` refuses any prop that holds scopes.
- **Only props go to the view, and every prop does.** A plain public field of a scope never goes on the wire, and the contract generator refuses it. It refuses a `transient` prop too, and one that holds a presenter, the application or a scope inside a value.
- **What no view reads is the presenter's own:** `private final Prop<CustomerRow> row = state("row");` in the presenter, never a prop of the scope ([ADR 0167](../../../docs/adr/0167-what-a-presenter-keeps-for-itself-is-its-own-state.md)).
- **A scope's declarations are checked once,** when it first belongs to an application: its form names do not clash. A list of files, a list's order or a ciphered value is an event's value, refused when a field is made of it. That a field goes under its own name is checked by the view contract's generator, at build time: nothing reads a scope by reflection at run time.
- **A prop is declared with its name, the property's:** `prop("title", "Pets")`, `scopes("rows")`, `errorProp("error")`, `keptProp("notice", "")`, `downloadProp("receipt")`; a field takes its own from its `FormParam`, and its mark is `"<field>Error"`. It is the name the prop goes to a remote client as, and a failure names it by it (`CartScope.rows`). The scope refuses a prop with no name and a name given twice; the view contract's generator refuses, at build time, a name that is not the property's and a prop no public field holds ([ADR 0162](../../../docs/adr/0162-a-prop-is-declared-with-its-name.md)).
- **One `ErrorProp` per scope**, never a code and a message in props of their own. No error is `null`.
- **A notice the user must still see after a failed navigation is a `keptProp`** (`RootScope.errorMessage`, `RootScope.errorSeq`, `RootScope.dialog`).

**See:** [ADR 0040](../../../docs/adr/0040-a-scope-goes-as-a-patch-of-what-changed.md), [ADR 0047](../../../docs/adr/0047-the-error-a-scope-shows-is-one-prop.md), [ADR 0056](../../../docs/adr/0056-a-value-set-again-equal-is-no-change-and-a-prop-is-drawn-again-alone.md), [ADR 0075](../../../docs/adr/0075-a-released-presenter-runs-and-asks-nothing-and-a-scope-declares-its-rows.md). Classes: `Scope`, `Prop`, `ScopesProp`, `ErrorProp`, `ScopeError`.

---

## 2. Events

**When:** the user does something on the screen (a click, a submitted form) and the presenter must act on it.

The scope declares each event as a final field, with its code and the form values it reads:

```java
public class ProductScope extends Scope {

    public static final String CLASS_ID = "48b693f67410";

    public final Event onOpenProducts = event(1);
    public final EventOf<Integer> onAddToCart = eventOf(2, FormParam.asInt("p.quantity"));
    public final EventOf<String> onChangePrice = eventOf(3, FormParam.asString("p.price"));
    public final EventOf<ChosenFile> onChangeImage = eventOf(4, FormParam.file("p.image"));
}
```

The presenter binds each event once, in its constructor, to a method named like the field:

```java
public ProductPresenter(StoreApplication app) {
    super(app, new ProductScope());
    this.scope.onOpenProducts.bind(this::onOpenProducts);
    this.scope.onAddToCart.bind(this::onAddToCart);
    this.scope.onChangePrice.bind(this::onChangePrice);
    this.scope.onChangeImage.bind(this::onChangeImage);
}
```

### The pieces

| Piece | What it is |
|---|---|
| `event(code)`, `eventOf(code, p)`, `eventOf2(code, p, q)`, `eventOf3(code, p, q, r)` | `Event`, `EventOf<T>`, `EventOf2<T, U>`, `EventOf3<T, U, V>` |
| `silentEvent(...)`, `silentEventOf(...)` | An event the view sends without the user (a measured size); the page does not show itself busy |
| `FormParam.asLong`, `asInt`, `asString` | A plain value from the form data |
| `FormParam.asEnum(name, Type.class)` | A constant of the enum, by its name; absent, `null` or `""` is none (`null`), another name is the client's mistake |
| `FormParam.asSort(name, Fields.class)` | A list's order, `List<SortTerm<Fields>>`: its terms by name, comma-separated (`BALANCE:desc,NAME`); absent or `""` is no terms |
| `FormParam.ciphered(name)` | A text the client ciphers with its connection's key (a password) |
| `FormParam.file(name)`, `FormParam.files(name)` | A `ChosenFile`, or a list of them ([section 10](#10-files)) |
| `FormParam.of(name, decoder)` | Any other decoding (a boolean: `FormParam.of(name, Boolean.TRUE::equals)`) |

What a view reads of the scope is typed by the same generated contract: a scope's enum is a type of it, in TypeScript a `const` object and a type of one name (`AlertSeverity.ERROR`), in Dart an enum (`AlertSeverity.error`), in Java `AlertSeverityContract`; an event's sender takes `Type | null` ([ADR 0123](../../../docs/adr/0123-a-scopes-enum-keeps-its-constants-in-the-view-contract.md)).

### Rows: bind the methods of a small object

A row's events need to know which item the row is. Bind them to the methods of an object that holds it, as `CartPresenter.RowEvents` does:

```java
private CartScope.CartItemScope newRow(long productId) {
    var row = new CartScope.CartItemScope();
    row.id.set(productId);
    var events = new RowEvents(productId);
    row.onRemove.bind(events::onRemove);
    row.onModifyQuantity.bind(events::onModifyQuantity);
    return row;
}

private final class RowEvents {

    private final long productId; // set by its constructor

    void onModifyQuantity(Integer quantity) {
        modifyQuantity(productId, quantity);
    }
    ...
}
```

### What the user types: form fields

A field of a form is one declaration, a `FieldProp<T>`: the value, its form data name and decoding, and when a change reaches the host. `field(param, initial)` goes with the page's next event, with no message of its own; `liveField(code, param, initial)` goes at once, as a silent event with that code. The presenter binds a reaction only where it has one, `onInput`, by method reference named like the field: it runs as an action of the presenter, only when the value changed. Example on an imaginary application:

```java
public class NoteScope extends Scope {

    public static final String CLASS_ID = "0a1b2c3d4e5f";

    /** The note's title, read when it is saved. */
    public final FieldProp<String> title = field(FormParam.asString("title"), "");

    /** The note's text, whose count of letters follows the typing. */
    public final FieldProp<String> text = liveField(2, FormParam.asString("text"), "");

    public final Prop<Integer> letters = prop("letters", 0);

    public final Event onSave = event(1);
}

public NotePresenter(NotesApplication app) {
    super(app, new NoteScope());
    this.scope.onSave.bind(this::onSave);
    this.scope.text.onInput(this::onText);
}

private void onText(String text) {
    this.scope.letters.set(text.length());
}
```

The view writes through the emitter's writer named by the field, `send.title(value)` and `send.text(value)`; a local view calls `scope.text.input(value)`. The writer keeps the view's state of the field too, so a view binds the field directly (`value={scope.text}`, `onInput={(e) => send.text(e.currentTarget.value)}`) and a value the presenter writes back reaches it (ADR 0127). A field holds a text, a number, a boolean, an enum, a day, a moment or a time, and goes in the form data under its own name: `field(FormParam.asString("title"), "")` on the field `title` (the prefix `p.` is an event's parameters'). What the user typed is held without a redraw; what the presenter writes back (a value normalized) goes out as any prop's change, and a value equal to what was typed does not. A ciphered value is no field: a password goes as the value of the event that uses it, since a field goes back to the client with its scope.

### What is wrong with a field: marks and checks

A field that shows what is wrong with it is a `MarkedField<T, M>`, made with `markedField` or `markedLiveField`. Its mark, `error`, is a `Prop<M>` of the application's message, `null` for nothing, and goes to the client beside the field as `"<field>Error"`. The presenter runs a form's checks as one, in a `FormChecks<M>` over its scope. Each field's checks are declared in order: `atOnce(field, rule)` marks a wrong value as soon as it is typed, and `onSubmit(field, rule)` marks only once the form was submitted (a required field). A field's mark is the first check that finds something wrong. Each input that changes a checked field, or one the form `tracks`, runs the checks after the field's reaction and makes the form changed. The form's `submitted` and `changed` are props of its scope, so a failed navigation takes them back (ADR 0132). Example on an imaginary application:

```java
public final MarkedField<String, Message> title = markedLiveField(2, FormParam.asString("title"), "");
public final Prop<Boolean> dirty = prop("dirty", false);

private final FormChecks<Message> form = this.<Message>formChecks()
        .onSubmit(this.scope.title, Checks::required)
        .atOnce(this.scope.title, Checks::shortest3)
        .changedIn(this.scope.dirty);

private void onSave() {
    if (!this.form.submit()) {
        return;                                  // every field marked
    }
    ...
}
```

The view draws the mark next to the field, `scope.titleError`. After loading a record into the fields, the presenter calls `form.reset()` (a new draft, neither submitted nor changed) or `form.check()`; `valid()` answers whether the form may be saved without marking anything.

### Days, moments and times

A `LocalDate`, `LocalDateTime` or `LocalTime` travels as one ISO text, the seconds always written: `2026-12-29`, `2026-12-29T09:30:00`, `09:30:00` (`IsoText` of `framework-commons`). The form data reads one with `FormParam.asDate(name)`, `asDateTime`, `asTime`, and the address with `getParameterAsDate/DateTime/Time(name, byDefault)`; in the form data, absent or `""` is `null`, and a text that is no real day or time (`2026-02-29`, `24:00`) is the client's mistake, since the typed sender sends only a day or none ([ADR 0141](../../../docs/adr/0141-a-form-value-that-is-no-day-is-the-clients-mistake.md)); in the address, it reads as the default. The generated contract types them: in TypeScript `IsoDate`, `IsoDateTime` and `IsoTime`, branded strings a view makes with `of(text)` (`null` for none); in Dart extension types of the same names; in the Java clients a `String` (ADR 0131).

```java
public final FieldProp<LocalDate> startsOn = field(FormParam.asDate("startsOn"), null);
```

```tsx
<input type="date" value={scope.startsOn ?? ""}
       onInput={(e) => send.startsOn(IsoDate.of(e.currentTarget.value))} />
```

### Plain actions no client fires

A presenter field that something local runs (a timer, a test, a desktop view) is an `Action`, `ActionOf`, `ActionOf2` or `ActionOf3`, made with `action(...)`, `actionOf(...)`, `actionOf2(...)`, `actionOf3(...)`. It is guarded like an event. Example on an imaginary application:

```java
private final Action refresh = action(this::refresh);
```

### Rules

- **Bind by method reference, named like the field, never a lambda** (`scope.onX.bind(this::onX)`). Binding the same event twice fails.
- **A code is unique within its scope.** A code declared twice fails when the scope is made.
- **The view never sees a code or a form data name.** It sends through the emitter generated for its scope (`send.onAddToCart(quantity)`); `GenerateViewContract` writes it, and `ViewContractTest` fails when it is stale.
- **The presenter never dispatches the client's events.** The host calls `scope.dispatch(code, formData)` and `scope.sync(formData)` (which applies the fields that go with the next event). A code not declared, an event not bound or a value that does not decode is a `ClientInputException`, the client's mistake.
- **An event decodes, it does not validate.** A value the client sends is input: check it in the handler (`if (quantity == null) ...`).
- **While the page's connection is down, the bridge refuses a view's event**, and the fields set for it are dropped; the page shows the state from the browser scope's `error` ([ADR 0121](../../../docs/adr/0121-a-page-takes-no-event-while-its-connection-is-down.md)).

**See:** [ADR 0043](../../../docs/adr/0043-the-scope-declares-its-remote-contract.md), [ADR 0045](../../../docs/adr/0045-a-remote-event-is-a-final-field-of-the-scope.md), [ADR 0051](../../../docs/adr/0051-the-generated-contract-sends-the-events-and-types-the-state.md), [ADR 0080](../../../docs/adr/0080-a-scope-dispatches-its-events-and-only-who-publishes-the-address-writes-it.md), [ADR 0126](../../../docs/adr/0126-a-form-field-is-one-declaration-of-the-scope.md). Classes: `Event`, `EventOf`, `EventOf2`, `EventOf3`, `ScopeEvent`, `FormParam`, `FieldProp`, `Action`, `ActionOf`, `DeclaredEvents`.

---

## 3. The turn of the actions

**When:** you need to know what runs when, or code outside an event (a timer, a callback) must change the screen.

Every event, plain action, delivery answer and dialog answer of one application runs in **the turn of the actions**: one at a time, in the order they arrive. A double click on "Buy" makes two purchases one after the other, never interleaved.

Code that runs off the turn (a timer, a callback of another thread) takes a turn with `app.runAction(...)` before it touches a scope. `CartPresenter.clearErrorAfterDelay` schedules a clear that way ([section 7](#7-a-failed-navigation-is-undone)).

### What a failure does

An event's handler that throws goes to the presenter's `onActionFailure(Exception)`. By default it calls `app.alertUnexpectedError(...)`. The Store's application shows the error as a toast ([section 12](#12-texts-and-messages)), or signs out when the session ended. After every event the address is republished.

Handle what you expect and rethrow the rest: `CartPresenter.onBuy` shows `Api.Error.UNAVAILABLE` on the screen and rethrows any other `ApiException`, which becomes the toast.

### Waiting for the user inside an action: `await`

An action that needs an answer another action gives waits with `app.await(answer)`. While it waits, the other actions run. Example on an imaginary application:

```java
private Answer<Boolean> overwrite;

private void onImport() {
    if (fileExists()) {
        this.overwrite = new Answer<>(); // one answer per question
        this.scope.askOverwrite.set(true);
        if (!this.app.await(this.overwrite)) {
            return;
        }
    }
    importNow();
}

private void onOverwriteAnswered(Boolean yes) {
    this.overwrite.complete(yes); // the first answer counts
}
```

### Rules

- **Never block the turn.** A slow call goes in a `Delivery` ([section 8](#8-loads-off-the-turn)); waiting for the user goes through `await` or a dialog.
- **`await` runs only inside an action, and not inside a navigation.** Both fail with `IllegalStateException`.
- **After `await`, check again what you read before.** Other actions ran; the presenter may have been released.
- **`runAction` takes the turn but does not guard.** A callback that may fail or outlive its presenter is a plain `action(...)`: it also skips a released presenter and sends a failure to `onActionFailure`.
- **For a confirmation, use the application's dialogs** ([section 9](#9-dialogs)): they need no `await`.

**See:** [ADR 0021](../../../docs/adr/0021-actions-run-one-at-a-time.md), [ADR 0039](../../../docs/adr/0039-what-a-failed-navigation-cannot-undo-waits-for-its-commit.md), [ADR 0057](../../../docs/adr/0057-a-navigation-finishes-whole-before-the-next-one-and-its-failures-go-together.md), [ADR 0074](../../../docs/adr/0074-a-write-takes-the-turn-when-free-and-never-reads-the-presenters.md). Classes: `CubeApplication` (`runAction`, `await`, `alertUnexpectedError`), `AbstractPresenter.onActionFailure`, `Answer`.

---

## 4. Navigation and history

**When:** the screen must go to another place, or the address must change.

Navigate through the keys of the destination:

```java
new ProductKeys(this.app)
        .withProductId(productId)
        .flip();
```

The navigation walks the path from the root to the target. Each presenter on the way gets `applyParameters(intent, initialization, deepest)`:

| Argument | Means |
|---|---|
| `intent` | The parameters of the navigation; its place is the target |
| `initialization` | `true` the first time this presenter is made |
| `deepest` | `true` when this presenter is the target itself |

From `ProductPresenter`:

```java
@Override
public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
    var keys = new ProductKeys(this.app, intent);
    var newProductId = keys.productId();
    if (newProductId == null) {
        new HomeKeys(this.app, intent).flip(); // nothing to show: redirect
        return false;
    }
    ...
    keys.showInParent(this.scope);
    return true;
}

@Override
public void publishParameters(CubeIntent intent) {
    new ProductKeys(this.app, intent)
            .withProductId(this.scope.product.get() != null ? this.scope.product.get().id : null);
}
```

`publishParameters` writes what the presenter shows back into the address. It runs after every action, not only after a navigation.

The address is the user's to read, type and keep: an enum's constant goes there by its code, its name in lower camel case (`MEDICAL_NOTES` → `medicalNotes`), or the code an enum that implements `Coded` gives it (`DAYS7("7d")`); a list's order by its terms' codes (`petCount:desc,name`); a list's page counted from 1, the first left out ([ADR 0130](../../../docs/adr/0130-a-lists-page-is-counted-from-one-in-the-address-and-the-presenter.md)). What the address says that no constant has reads as none, and the keys' default applies ([ADR 0125](../../../docs/adr/0125-a-lists-order-is-typed-terms-from-the-address-to-the-criteria.md)):

```java
public PetTab tab() {
    return intent().getParameterAsEnum(P.TAB, PetTab.class, PetTab.DATA);
}

public PetKeys withTab(PetTab tab) {
    intent().setParameter(P.TAB, tab == PetTab.DATA ? null : tab); // nothing for the default
    return this;
}

public List<SortTerm<CustomerSort>> sort() {
    return intent().getParameterAsSort(P.SORT, CustomerSort.class, 3);
}

public CustomersKeys withSort(List<SortTerm<CustomerSort>> sort) {
    intent().setSortParameter(P.SORT, sort);
    return this;
}

public int page() {
    return intent().getParameterAsPage(P.PAGE);     // 1 for none, or what is no page
}

public CustomersKeys withPage(int page) {
    intent().setPageParameter(P.PAGE, page);       // the first page leaves the address
    return this;
}
```

The presenter keeps the page asked within the list's pages with `PageCount` (`framework-commons`): `new PageCount(total, PAGE_SIZE)` gives `pages()`, `clamp(page)` and `offsetOf(page)`, the row the page starts at.

### Which call for the history

| The user did | Back should | Call |
|---|---|---|
| Opened another screen | Return to this one | `keys.flip()` |
| Saved a form and opened what it made; closed a dialog; was redirected | Skip the step just left | `keys.flipReplacing()` |
| Switched a tab (a parameter changed in place) | Skip the tab switch | `app.replaceHistoryEntry()` in the event, then change the prop |
| Deleted a record from a dialog over it, after pages inside it | Go to where the record was opened from | `keys.flipReplacing(RecordKeys.PLACE)` |

From `CartPresenter`, the receipt takes the place of the cart just bought:

```java
new ReceiptKeys(this.app)
        .withPurchaseId(purchaseId)
        .withPurchaseMade(true)
        .flipReplacing();
```

A tab, on an imaginary application:

```java
private void onSelectTab(Integer tab) {
    this.app.replaceHistoryEntry();
    this.scope.tab.set(tab); // publishParameters writes it; the address replaces the entry
}
```

### Rules

- **Only the keys know the names in the intent.** Presenters never read or write a parameter by a literal name. Each keys class declares its place and a two-letter prefix.
- **List every place in the application** (`StoreApplication.PLACES`); `CubeApplication(places)` refuses a name twice, no root or two roots.
- **A getter of the keys never throws.** The address is input: it answers a usable value or `null`. Ids start at 1.
- **Redirect inside `applyParameters` with the intent in transit** (`new HomeKeys(this.app, intent).flip()`) and answer `false`. A new intent would lose what the address brought.
- **A presenter reused by place reads its parameters on every call**, not only when `initialization` is `true`: the user may come back with another id.
- **A failure thrown from `applyParameters` fails the whole navigation**; the caller of `flip()` can catch it (`HomePresenter` catches `ProductNotFoundException`).

**See:** [ADR 0003](../../../docs/adr/0003-places-declared-by-keys-classes.md), [ADR 0064](../../../docs/adr/0064-the-application-holds-its-places-root-scope-and-dialogs.md), [ADR 0102](../../../docs/adr/0102-an-address-may-take-the-place-of-the-current-history-entry.md), [ADR 0114](../../../docs/adr/0114-an-address-may-take-the-place-of-the-entries-back-to-where-a-place-began.md), [ADR 0115](../../../docs/adr/0115-an-addresss-parameters-come-in-the-order-of-the-path.md). Classes: `CubeKeys`, `CubeIntent`, `CubePlace`, `CubeApplication` (`flip`, `replaceHistoryEntry`, `replaceHistoryEntries`), `HistoryReplace`.

---

## 5. Guards

**When:** a part of the application needs a condition (a signed-in user, a role) before any of its screens opens.

A guard is a presenter of a place above the screens it protects. It shows nothing (`EmptyScope`) and redirects in `applyParameters`. From the Store's `RestrictedPresenter`:

```java
@Override
public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
    if (this.app.getSubject() == null) {
        new OpenKeys(this.app, intent).flip(); // no user: the open area
        return false;
    }
    if (deepest) {
        new HomeKeys(this.app, intent).flip(); // a guard is no screen: the default one
        return false;
    }
    return true;
}
```

### Taking the user back where they were going

The intent's place is the navigation's **target**, for every presenter on the way. A guard can hand the address it refuses to the sign-in. Example on an imaginary application:

```java
// the guard; a new intent loses nothing, since next carries the whole address
if (!signedIn) {
    new SignInKeys(this.app)
            .withNext(intent.toString())
            .flipReplacing();
    return false;
}
```

The sign-in keeps `next` in its scope, publishes it so a reload keeps it, and goes there once signed in:

```java
@Override
public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
    var keys = new SignInKeys(this.app, intent);
    this.scope.next.set(keys.next());
    keys.showInParent(this.scope);
    return true;
}

@Override
public void publishParameters(CubeIntent intent) {
    new SignInKeys(this.app, intent).withNext(this.scope.next.get());
}

private void signedIn() {
    var next = this.scope.next.get();
    if (next != null) {
        this.app.flip(next);
    } else {
        new HomeKeys(this.app).flipReplacing();
    }
}
```

### What the guard can ask the intent

| Call | Answers |
|---|---|
| `intent.getPlace()` | The target place of the navigation |
| `intent.goesThrough(place)` | Whether `place` is the target or one above it |
| `intent.toString()` | The target's address, as `app.flip(String)` takes it |

### Rules

- **A guard answers `false` after it redirects.** The navigation stops there; the redirect is a navigation of its own.
- **A guard with `deepest == true` redirects to a real screen.** A guard has no screen of its own.
- **`next` is input from the address.** `app.flip(String)` reaches only the application's places (an unknown name goes to the root), and every guard on the way runs again, so it opens nothing the user may not see.
- **A guard decides what the screen offers, never what the user may do.** The server checks every action again ([security guide](security-guide.md)).

**See:** [ADR 0108](../../../docs/adr/0108-the-intent-names-where-the-navigation-goes.md). Classes: `CubeIntent` (`getPlace`, `goesThrough`, `toString`), `CubeApplication.flip(String)`, `EmptyScope`, `CubePresenter`.

---

## 6. Composition: slots, segments and child presenters

**When:** a screen is made of pieces. Choose the kind of piece first:

| The piece | Has its own address? | Has state, loads or dialogs of its own? | Use |
|---|---|---|---|
| A screen the user goes to (product, cart) | Yes | Yes | A **place** with a slot in its parent |
| A panel the owner fills and whose events the owner binds (the Home's products panel) | No | No | A **segment** |
| A tab with its own load, a picker several screens host, a dashboard card | No | Yes | A **child presenter** |

### A place in its parent's slot

The parent offers a slot; the child shows its scope in it. In the Store the keys carry the slot (`RootKeys.withParentSlot`, `RootKeys.showInParent`, over `CubeIntent.setScopeSlot` and `CubeIntent.showScope`). From `HomePresenter`:

```java
this.contentSlot = this::setContent; // in the constructor

// applyParameters
keys.showInParent(this.scope); // the Home in the root's slot
if (deepest) {
    this.setContent(null);
} else {
    keys.withParentSlot(this.contentSlot); // a slot for the place below
}
```

The parent's scope holds the child's in `public final Prop<Scope> content = prop("content");`, and its view draws the view of `scope.content.get()`.

### A segment

A segment is a public static inner scope of the owner's scope, with its own `CLASS_ID`. The owner makes it, binds its events and sets it into a prop. From `HomeScope` and `HomePresenter`:

```java
public static class ProductsPanelScope extends Scope {

    public static final String CLASS_ID = "a1b2c3d4e5f6";

    public final Prop<List<ProductInfo>> products = prop("products");
    public final EventOf<Long> onOpenProduct = eventOf(1, FormParam.asLong("p.productId"));
}

public final Prop<ProductsPanelScope> productsPanel = prop("productsPanel"); // in HomeScope

// HomePresenter
private final HomeScope.ProductsPanelScope productsPanel = new HomeScope.ProductsPanelScope();

// constructor
this.productsPanel.onOpenProduct.bind(this::onOpenProduct);

// applyParameters, on initialization
this.scope.productsPanel.set(this.productsPanel);
```

### A child presenter

Example on an imaginary application: an order screen with a history tab that loads on its own.

```java
public class HistoryTab extends ChildPresenter<ShopApplication, OrderPresenter, HistoryTabScope> {

    private final Delivery<List<HistoryLine>> load = delivery(this::showLines, this::loadFailed);

    public HistoryTab(OrderPresenter owner) {
        super(owner, new HistoryTabScope());
        this.scope.onRefresh.bind(this::onRefresh);
    }

    void show(long orderId) {
        ... // the owner hands the child its part
    }
}
```

The owner makes it, shows its scope and lets it go:

```java
if (this.history == null || this.history.isReleased()) {
    this.history = new HistoryTab(this);
}
this.history.show(orderId);
this.scope.tab.set(this.history.scope);

// the user closed the tab
this.releaseChild(this.history);
```

### Rules

- **Read the slot on every `applyParameters`**, not only on initialization: a presenter reused by place may be offered another slot. A missing slot fails, naming the place.
- **The presenter never makes or releases a view.** Each rendering technology draws the scope and releases the views no drawing asked for.
- **A segment has no presenter.** The owner fills it and binds its events; it is not a destination.
- **A child is released with its owner**, its own children first; earlier with `releaseChild(child)`, which inside a navigation waits for its commit. Never call `child.release()` yourself: that is the hook a presenter overrides.
- **A child kept in a field may come back released** after a failed navigation that made it: check `isReleased()` and make it again.
- **The owner decides which children exist.** It reads and publishes their part of the address in its own `applyParameters` and `publishParameters`.

**See:** [ADR 0002](../../../docs/adr/0002-the-cube-knows-only-scopes.md), [ADR 0084](../../../docs/adr/0084-a-presenters-slot-is-required-and-the-core-holds-at-its-edges.md), [ADR 0098](../../../docs/adr/0098-a-child-presenter-takes-care-of-a-segment-with-state-of-its-own.md). Classes: `ScopeSlot`, `CubeIntent` (`setScopeSlot`, `showScope`), `ChildPresenter`, `AbstractPresenter` (`releaseChild`, `isReleased`).

---

## 7. A failed navigation is undone

**When:** a presenter changes state during a navigation that can fail (a load that throws, a redirect, a guard).

While a navigation runs, the framework journals every prop `set`. If the navigation fails, each prop gets its exact previous value back, and the presenters the navigation made are released. What lives outside the props is not journaled.

| What changes | Where it goes |
|---|---|
| What the screen shows | A prop |
| A timer, a subscription, a listener started or stopped | `app.afterCommit(...)` |
| A load whose answer comes later | A `Delivery` (it waits for the commit by itself) |
| What the presenter keeps for itself, which no view reads | Its own `state(...)` |
| A notice the failure must not take back | A `keptProp(...)` |
| A load's token, a sequence number | A counter that only goes up |

From `CartPresenter`: the timer is swapped only once the navigation is accepted.

```java
private void clearErrorAfterDelay() {
    this.app.afterCommit(() -> {
        if (this.isReleased()) {
            return;
        }
        if (this.pendingErrorClear != null) {
            this.pendingErrorClear.remove();
        }
        // the timer fires off the turn: the clear takes a turn
        this.pendingErrorClear = ScheduledExecutor.BEAN.get().schedule(() -> this.app.runAction(() -> {
            this.scope.error.clear();
        }), Duration.ofSeconds(3));
    });
}
```

Outside a navigation, `afterCommit` runs at once.

A presenter may run an action of its own inside `applyParameters`. It publishes no address there: the navigation publishes once, when it ends, accepted or undone ([ADR 0169](../../../docs/adr/0169-an-action-inside-a-navigation-publishes-no-address.md)).

### A plain field or `state`?

The journal is written inside `Prop.set`: the first time a navigation changes a prop, the value it had is kept. An assignment to a plain field calls nothing, so the framework neither sees it nor can undo it.

A presenter that stays on the path is reused, and its `applyParameters` runs again with the new address. This one remembers which customer it loaded, in a plain field:

```java
private Long loadedFor;                                  // wrong: a failed navigation leaves it changed

@Override
public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
    var id = new CustomerKeys(this.app, intent).customerId();
    if (!Objects.equals(id, this.loadedFor)) {
        this.loadedFor = id;
        this.scope.customer.set(null);
        this.load.start(() -> this.app.actions()
                .run(new CustomerQuery().withCustomerId(id))
                .customer());
    }
    return true;
}
```

The screen shows customer 1, the user goes to customer 2, and a presenter further down the path fails:

| After the failure | `scope.customer` | `loadedFor` |
|---|---|---|
| A plain field | customer 1 | **2** |
| `state("loadedFor")` | customer 1 | 1 |

With the plain field, the next trip to customer 2 finds it "loaded already": nothing is fetched, and the screen keeps customer 1 under customer 2's address. The field is the presenter's own state:

```java
private final Prop<Long> loadedFor = state("loadedFor");
```

It is read with `get()` and changed with `set(...)`, as any prop.

| The field | Use |
|---|---|
| Changed by `applyParameters`, or by what it calls, and read later | `state(name)`, or a prop of the scope when the view reads it |
| Given once and never changed: a service, a `Delivery`, a slot | A plain `final` field |
| Meant not to come back: the counter that gives a load's token | A plain field that only goes up |
| A timer, a listener, a subscription | A plain field, changed inside `app.afterCommit(...)`: giving the reference back would not start again what was stopped |

### Testing it: `UndoProbe`

`UndoProbe.install(app)` tries every navigation first and undoes it, then reports what did not come back exactly. From the Store's `CartTimerAndListenersTest`:

```java
var probe = UndoProbe.install(this.app);
var cartView = addToCart(homeView, DBReset.WILSON_BALL_ID, CartManager.MAX_QUANTITY + 1);
probe.uninstall();
```

In your own tests, end with `probe.assertUndoable()`.

### Rules

- **What a reused presenter changes in a navigation goes in props,** the scope's or its own (`state`). A plain field changed in `applyParameters` is not brought back ([why](#a-plain-field-or-state)).
- **The undo gives back the exact value.** Do not rebuild state from the source on failure; the journal already did it.
- **Keep what the screen shows in the scope, not beside it.** `ReceiptPresenter` reads the shown purchase id from `scope.receipt`, so a failed navigation gives both back together.
- **An `afterCommit` effect checks `isReleased()`** when it touches the presenter: it runs after the commit, when a later step may have let it go.
- **`setSilently` is not journaled.** Use it only for what the view writes back.

**See:** [ADR 0037](../../../docs/adr/0037-a-failed-navigation-is-undone-not-walked-back.md), [ADR 0039](../../../docs/adr/0039-what-a-failed-navigation-cannot-undo-waits-for-its-commit.md). Classes: `PropJournal`, `CubeApplication.afterCommit`, `Scope.keptProp`, `UndoProbe` (`install`, `assertUndoable`, `differences`, `uninstall`).

---

## 8. Loads off the turn

**When:** the screen loads something from the server and should not wait for it on the turn of the actions.

A `Delivery` is made once, in a field, with what to do with the answer and with a failure. It is started as often as the screen needs. From `HomePresenter`:

```java
private final Delivery<List<ProductInfo>> productsLoad = delivery(this.productsPanel.products::set,
        caught -> loadFailed("products", caught));

private void loadProducts() {
    var actions = this.app.actions();
    this.productsLoad.start(() -> actions.run(new ProductListQuery()
            .withLimit(1000))
            .products()
            .stream()
            .map(ProductInfo::of)
            .toList());
}
```

The call runs off the turn. Its answer comes back in a turn of its own, guarded as an action.

### Which delivery

| The load | Make it with | A remote client |
|---|---|---|
| The screen needs it to show up (the Home's products) | `delivery(done, failed)` | Is told `"pending"` and holds the navigation until it comes |
| It only completes the screen (the purchase history) | `delivery(done, failed).complementary()` | Draws the navigation at once; the answer comes after |
| It is long and reports its steps (an image upload) | `delivery(done, failed).reporting(progressed)` | Gets each step as a change of the screen |

### A load that reports its progress

From `ProductPresenter`: the call reports its own step, then hands its `Progress` to an action that reports the server's steps.

```java
private final Delivery.Reporting<ProductImageUpdate, Message> imageUpload = delivery(this::imageReplaced,
        this::imageRefused)
        .reporting(this::imageProgressed);

this.imageUpload.start(progress -> {
    progress.report(Messages.productImageReading());
    var image = read.get();
    if (!progress.wanted()) {
        return null; // a later start or the release made it stale
    }
    var update = new ProductImageUpdate()
            .withProductId(productId)
            .withImage(image);
    actions.run(update, progress.from(ProductPresenter::messageOf));
    return update;
});

private void imageProgressed(Message step) {
    this.scope.imageProgress.set(step);
}
```

`progress.from(map)` turns the action's own progress values (`ProductImageUpdate.Step`) into what the presenter shows. In the process the action's reports come as given; over REST the `HttpActionRunner` follows the server's task. The [actions guide](actions-guide.md) shows the action's side.

### Rules

- **Read what the call needs before `start`, on the turn.** The call runs off the turn: it must not read props. `HomePresenter` builds the `PurchasesPageQuery` and takes `app.actions()` first.
- **A later start makes the earlier answers stale.** Only the answer of the last start is applied: the page asked last, not the one that came last. `cancel()` makes them all stale.
- **A start or a `cancel()` inside a navigation waits for its commit.** A navigation that fails starts nothing and gives up nothing: a load on its way before it is still answered. Of several in one navigation, only the last counts ([ADR 0168](../../../docs/adr/0168-a-failed-navigation-leaves-a-load-on-its-way.md)).
- **A released presenter gets no answer and no report.** Long calls check `progress.wanted()` and stop early.
- **Reports that come faster than their turns are merged; the newest wins.** No report is applied after the answer.
- **A failure handler decides what is expected.** Rethrow what is not (an expired session, in `HomePresenter.loadFailed`), and it goes to `onActionFailure`.
- **A list the presenter already holds is searched on the turn, with the database's rule**: `var asked = Words.split(scope.search.get());` then `Words.matches(item.name(), asked)` (`Words`, `framework-commons`; [ADR 0129](../../../docs/adr/0129-the-folding-of-text-is-one-rule-for-the-database-the-actions-and-the-presentations.md)), no load.

**See:** [ADR 0044](../../../docs/adr/0044-a-load-runs-off-the-turn-of-the-actions.md), [ADR 0053](../../../docs/adr/0053-a-load-the-screen-does-not-need-is-complementary.md), [ADR 0088](../../../docs/adr/0088-a-release-settles-every-delivery-and-the-core-keeps-its-public-api.md), [ADR 0104](../../../docs/adr/0104-a-load-reports-its-progress-while-it-runs.md), [ADR 0116](../../../docs/adr/0116-a-long-action-reports-how-far-it-got-to-its-caller.md). Classes: `Delivery`, `Delivery.Reporting`, `Delivery.Progress`, `ProgressSink` (`framework-commons`), `CubeApplication.MAX_DELIVERIES_RUNNING`.

---

## 9. Dialogs

**When:** the presenter must ask the user before doing something that cannot be taken back, or tell them something they close.

The application makes one `Dialogs`, over a kept prop of the root scope. From `StoreApplication`:

```java
private final Dialogs<Message> dialogs = new Dialogs<>(this, this.rootScope.dialog::set);
```

A presenter asks, and gets the answer in a method of its own. From `HomePresenter`:

```java
private void onExit() {
    this.clearError();
    this.app.getDialogs()
            .confirm(this, Messages.homeSignOutQuestion(), this::signOutAnswered);
}

private void signOutAnswered(boolean yes) {
    if (yes) {
        this.signOut();
    }
}
```

An alert, from `CartPresenter`:

```java
this.app.getDialogs()
        .alert(this, AlertSeverity.WARNING, Messages.errorCartPricesChanged());
```

`confirm` and `alert` also take a title: `confirm(owner, message, title, answer)`, `alert(owner, severity, message, title)`.

### Rules

- **One dialog on screen at a time.** The others wait, in order.
- **The answer comes in a turn of its own**, guarded as an action of the presenter that asked, once, after the dialog left the screen. A double click does not answer twice.
- **A released presenter gets no answer**, and its dialogs go away with it.
- **A navigation accepted takes away every dialog asked before it.** One asked inside a navigation appears once the navigation is accepted; one asked by a navigation that fails never appears.
- **Check again in the answer what you read when you asked.** `ProductPresenter.changePrice` checks the product on screen is still the one it asked about.
- **The dialog's prop is sealed.** Only `Dialogs` sets `ConfirmScope` and `AlertScope` into it.

**See:** [ADR 0055](../../../docs/adr/0055-a-presenter-asks-and-tells-through-the-applications-dialogs.md), [ADR 0064](../../../docs/adr/0064-the-application-holds-its-places-root-scope-and-dialogs.md). Classes: `Dialogs`, `ConfirmScope`, `AlertScope`, `AlertSeverity`.

---

## 10. Files

**When:** the user sends a file to the presenter, or the presenter offers one to save or open.

### Receiving a file

The scope declares an event that carries it (`FormParam.file(name)` for one, `FormParam.files(name)` for a list). The event gives a `ChosenFile`: an id, and what the client **claims** of it (name, size, type). From `ProductPresenter`:

```java
private void onChangeImage(ChosenFile file) {
    if (file.size() > ProductImageUpdate.MAX_IMAGE || !(file.isOfType("image/png") || file.isOfType("image/jpeg"))) {
        this.errorImageInvalid(); // refused before reading a byte
        return;
    }
    var read = this.app.clientFile(file, ProductImageUpdate.MAX_IMAGE);
    this.imageUpload.start(progress -> {
        var image = read.get(); // off the turn
        ...
    });
}
```

`app.clientFile(file, limit)` answers a supplier of the whole file, refused when larger than `limit`. `app.clientFileHead(file, n)` answers its first bytes. Each fails with a `ClientFileException` (`TOO_LARGE`, `UNREADABLE`, `GONE`, `UNSUPPORTED`).

A local host (a desktop, a server-side web framework) keeps the file itself and fires the event with what it answers. Example:

```java
var chosen = app.keepClientFile(path.getFileName().toString(), "image/png", Files.size(path),
        () -> Files.readAllBytes(path));
scope.onChangeImage.run(chosen);
```

### Offering a file

| The file | Declare | The view |
|---|---|---|
| Saved at once, when the user asks for it | `public final DownloadProp download = downloadProp("download");` | Saves it; the host empties the prop once fetched |
| A link the user follows | `public final Prop<Download> invoice = prop("invoice");` | Shows a link |

From `ReceiptPresenter`:

```java
private void onDownload() {
    var receipt = this.scope.receipt.get();
    if (receipt != null) {
        this.scope.download.set(ReceiptFile.of(receipt, this.app.clientLocale()
                .language()));
    }
}
```

`ReceiptFile.of` makes it with `Download.of("receipt-" + id + ".txt", "text/plain; charset=utf-8", bytes)`.

### Rules

- **What the client says of a file is a claim.** Check the size and the type to spare a read, then let the server judge the bytes.
- **Read the bytes off the turn, inside a `Delivery`.** `read.get()` waits for the client.
- **Always pass a limit.** The read checks the size again, whatever the client claimed.
- **Each `Download` is one offer**, equal only to itself. `Download.of(name, type, supplier)` reads its content only when fetched; `.inline()` opens instead of saving.
- **A `downloadProp` saves once.** A local view takes it with `setSilently(null)` and saves it itself.

**See:** [ADR 0103](../../../docs/adr/0103-files-go-over-the-remote-channel.md). Classes: `ChosenFile`, `ClientFileException`, `FormParam` (`file`, `files`), `CubeApplication` (`clientFile`, `clientFileHead`, `keepClientFile`), `Download`, `DownloadProp`.

---

## 11. The client's language, time zone and clock

**When:** the presenter needs "now", "today", or the user's language.

| Call | Answers |
|---|---|
| `app.clientLocale()` | The `ClientLocale(language, timeZone)` the client told; `ClientLocale.UNKNOWN` until it tells |
| `app.clientLocale().language()` | The language tag, or `null` |
| `app.clock()` | The system's clock in the client's zone (the system's zone when the client told none) |
| `LocalDate.now(app.clock())` | Today, for the user |

Example on an imaginary application:

```java
private void onShowOverdue() {
    var today = LocalDate.now(this.app.clock());
    this.scope.overdue.set(this.invoices.stream()
            .filter(invoice -> invoice.dueDate().isBefore(today))
            .toList());
}
```

In a test, fix the clock: `app.setClock(Clock.fixed(instant, zone))` fixes the instant, and `app.clock()` answers it in the client's zone, as it always does; `setClock(null)` gives the system's back. The test host (`TestHost`, `framework-cube-test`) fixes it at `TestHost.NOW` and the client at `TestHost.LOCALE`.

### How it reaches the actions

The application's runner reads the locale at every call. Over REST, the `HttpActionRunner` sends `Accept-Language` and `X-Time-Zone`; in the process, the `LocalActionRunner` passes them to the invoker. The action's implementation reads them resolved in `ApiContext` (`language()`, `zone()`, `clock()`, `today()`). In the process the `LocalActionRunner` also runs the call at the application's clock, so a test that fixes `app.setClock(...)` fixes the actions' day too; over REST the server's clock applies ([ADR 0128](../../../docs/adr/0128-the-actions-a-presentation-runs-in-its-process-run-at-its-clock.md)).

### Rules

- **Never call `LocalDate.now()` or `Instant.now()` without the application's clock.** A remote view would show the server's day, and a test could not fix it.
- **The language and zone are the client's input.** They decide what the user is shown, never what the user may do.
- **A remote host sets them from the client's messages; a local host sets its own** with `setClientLocale`. Override `clientLocaleChanged(previous)` to react to a change.
- **Prices stay in US dollars**; only the formats follow the language.

**See:** [ADR 0101](../../../docs/adr/0101-the-client-tells-its-language-and-time-zone-and-the-application-has-a-clock.md). Classes: `ClientLocale` (`framework-commons`), `CubeApplication` (`clientLocale`, `setClientLocale`, `clientLocaleChanged`, `clock`, `setClock`), `ApiContext` (`framework-api-server`).

---

## 12. Texts and messages

**When:** the screen shows any text to the user.

A presenter puts a `Message` (a catalog key and its arguments) in the scope, never a text. The view translates it in the user's language. From `LoginPresenter`:

```java
scope.error.set(7, seconds != null
        ? Messages.errorSigninTooManySeconds(seconds)
        : Messages.errorSigninTooMany());
```

The catalog entry, in `br.com.wdc.store.i18n/src/main/catalog/en-US/common.json`:

```json
"error.signin.tooManySeconds": "Too many failed sign-ins. Try again in {seconds,number} s."
```

`GenerateMessages` (run by `StoreCodegen`) writes `Messages.errorSigninTooManySeconds(Number seconds)` from it.

A catalog takes up to 10,000 keys. A larger application gives each module a catalog of its own, its keys under the module's namespace (`finance.*`), and adds each module's texts to the application's at start (`AppMessages.add(FinanceTexts.CATALOG)`); a client loads its language before it draws (`loadLanguage`). See the [codegen README](../br.com.wdc.framework.codegen/README.md#the-texts) and [ADR 0117](../../../docs/adr/0117-a-catalog-of-any-size-compiles-and-a-large-application-splits-it-into-modules.md).

### Placeholders

| Placeholder | The factory takes | The view shows |
|---|---|---|
| `{name}` | Any value | Its text |
| `{n,number}` | `Number` | The number in the user's format |
| `{d,date}` | `LocalDate` | The date in the user's format |
| `{t,datetime}` | `Instant` | Date and time in the user's format |
| `{m,message}` | `Message` | A nested message, translated |
| `{n, plural, =0 {No pets} one {# pet} other {# pets}}` | `Number` | The branch for the number, by the language's CLDR rules |
| `{g, select, female {She} male {He} other {They}}` | `String` | The branch named by the value |

### The two system messages

- **A session that ends without the user asking** sends the user to the login, which says why. `StoreApplication.sessionEnded(LOST)` flips to `new LoginKeys(this).withSessionExpired(true)`; `LoginPresenter` reads `keys.sessionExpired()` and sets its own error. No toast.
- **An unexpected error** is a toast. `StoreApplication.alertUnexpectedError` sets `RootScope.errorMessage` and increments `RootScope.errorSeq`; the view shows a toast when the count changes, so the same message twice is two toasts. Both are `keptProp`s.

### Rules

- **No user-visible literal in a presenter or a view.** Every text is a catalog key, in en-US and pt-BR both.
- **Colors, spacing, radii and type come from the design tokens** (`br.com.wdc.store.design/src/main/tokens/tokens.json`), never literals in a view.
- **A count or a choice is one text** with `plural` or `select`; `other` is required in both.
- **An action's failure is shown by its code's text.** `ApiErrorMessages.of(caught)` maps `purchase.INVALID_ITEM` to `apiError.purchase.invalidItem`, with the failure's params as arguments.
- **Code that decides by language compares the catalog's `Language` constants** (`Language.match(app.clientLocale().language()) == Language.PT_BR`), never tag strings; the texts travel and are formatted by tag ([ADR 0124](../../../docs/adr/0124-the-catalogs-languages-are-an-enum.md)).
- **Generated code is committed.** `MessagesCatalogTest` and `DesignTokensTest` fail when it is stale.

**See:** [ADR 0027](../../../docs/adr/0027-design-tokens.md), [ADR 0028](../../../docs/adr/0028-ui-texts-in-one-catalog.md), [ADR 0042](../../../docs/adr/0042-message-arguments-are-typed.md), [ADR 0100](../../../docs/adr/0100-the-generators-and-the-migrations-are-modules-of-the-framework-and-a-message-has-plural-and-select.md). Classes: `Message`, `Messages`, `ApiErrorMessages`, `RootScope` (the Store's); `GenerateMessages`, `GenerateDesignTokens` (`framework-codegen`).

---

## 13. The session cycle

**When:** your application has signed-in users and must react when a session starts or ends.

The application extends `SessionApplication` (`framework-cube-session`). The framework runs the cycle; the application adds what is its own in three hooks. From `StoreApplication`:

```java
@Override
protected void sessionStarted(SessionUser user) {
    this.setSubject(Subject.of(user));
}

@Override
protected void sessionEnded(SessionEnd how) {
    this.setSubject(null);
    switch (how) {
        case SIGNED_OUT -> this.clientSessionStore()
                .remove(StorageKeys.CART);
        case LOST -> new LoginKeys(this)
                .withSessionExpired(true)
                .flip();
        case UNDONE -> {
            // the saved cart stays
        }
    }
}

@Override
protected void userRenewed(SessionUser user) {
    ... // the subject takes the roles the user holds now
}
```

### The cycle

| Call | Who calls it | Then |
|---|---|---|
| `startSession(user, persistentToken)` | The sign-in presenter, after `app.getSession().signIn(...)` | `sessionStarted(user)` |
| `resumeSession()` | The root presenter, on initialization | Signs in with the kept persistent token, once per run; `sessionStarted` |
| `undoSignIn()` | The sign-in, when the session could not start or the first screen failed to open | `sessionEnded(UNDONE)`; nothing after the release |
| `endSession()` | The user signs out | `sessionEnded(SIGNED_OUT)` |
| `sessionLost()` | The runner of `app.actions()`, when the server refuses the session (`SESSION_EXPIRED`) to an action that needs it | `sessionEnded(LOST)` |
| (a renewal of the access token) | The framework | `userRenewed(user)`, with the roles the user holds now |

### Rules

- **`app.user()` is already `null` in `sessionEnded`.** Clear what the application keeps of the user there.
- **A lost session goes to the login, which says why**; it is not a toast. The runner loses it before the presenter gets the refusal, so a presenter that shows its own failures needs nothing more; `alertUnexpectedError` checks `endedTheSession(caught)` first, to show nothing else.
- **Roles in the presentation decide what a screen offers**; the server checks every action again. Refresh what a screen offers in `userRenewed` or on a `FORBIDDEN` answer.
- **What the application keeps on the client** goes in `clientSessionStore()` (gone when the client closes) or `clientPersistentStore()` (across runs).

The server side (sign-in, sessions, tokens, who may take each action) is in the [security guide](security-guide.md).

**See:** [ADR 0035](../../../docs/adr/0035-a-remote-view-follows-its-user.md), [ADR 0079](../../../docs/adr/0079-the-application-keeps-the-sessions-cycle-and-the-seed-writes-where-it-was-sent.md), [ADR 0105](../../../docs/adr/0105-sign-in-and-sessions-are-modules-of-the-framework.md). Classes: `SessionApplication`, `SessionApplication.SessionEnd`, `UserSession` and `SessionStructs.SessionUser` (`framework-api`, `api.session`).
