# WDC Framework — Cube

Engine of the **Cube MVP** pattern — manages hierarchical presenters, intent-based navigation and reactive scopes. It has no view concept: what draws a scope (a component, a widget, a remote view) is up to each rendering technology.

---

## Concepts

```mermaid
graph LR
    App["CubeApplication"]
    Nav["CubeNavigation"]
    Place["CubePlace"]
    Intent["CubeIntent"]
    Pres["CubePresenter"]
    Slot["ScopeSlot"]
    Scope["Scope"]
    Tech["Rendering technology<br/><small>(outside the framework)</small>"]

    App -->|"contains"| Pres
    App -->|"navigates via"| Nav
    Nav -->|"steps"| Place
    Place -->|"factory →"| Pres
    Pres -.->|"scope"| Scope
    Pres -->|"hands the scope to the parent"| Slot
    Intent -->|"carries parameters and slots"| Pres
    Tech -->|"draws; setUpdater / clearUpdater"| Scope
```

### Navigation Cycle

1. The app declares the place tree as constants: `CubePlace.root("public", RootPresenter::new)` and, below it, `ROOT.child("home", HomePresenter::new)`. Each place's path comes from the tree, and its name is unique within it.
2. Builds a `CubeIntent` with parameters (key-value, query-string compatible).
3. Calls `app.flip(place, intent)` — or `app.flip("home?x=1")`, which finds the place by name (an unknown name goes to the root). The engine walks `place.getPath()` from the root to the destination:
   - Instantiates the missing presenters through the place's factory.
   - Invokes `applyParameters(intent, initialization, deepest)` on each presenter.
   - Releases the presenters that are not part of the hierarchy (calls `release()`, deepest first).
   - Calls `app.updateHistory()` so the host republishes the address. Inside a navigation it does not: the navigation publishes when it ends.
4. The rendering technology draws the root presenter's scope; each of its views asks for the views of the scopes it holds while it draws, and lets go of the ones it no longer holds. When it starts drawing a scope it installs the scope's updater (`scope.setUpdater(...)`), called when a scope `Prop` changes, and takes it back (`scope.clearUpdater(...)`) when it stops. `commitComputedState()` (derived state) is not part of the navigation: every host calls it on all presenters (`CubeApplication.commitComputedState()`) once per paint, before drawing — the remote host before writing the dirty scopes, and Vaadin, SWT and teavm.web before their own drawing (ADR 0022).

---

## Main Classes

| Class/Interface | Responsibility |
|-----------------|----------------|
| `CubeApplication` | App singleton — keeps the map of presenters and attributes, coordinates navigation |
| `CubePresenter` | Contract for presenters managed by navigation |
| `AbstractPresenter<A, S>` | Common base — app, the scope it is made with (`super(app, new XxxScope())`: bound to the application; `scope`, never null), `changed()` (requests a redraw of the scope) and the guarded actions for plain action fields no remote client fires (`action(fn)`, `actionOf(fn)`, `actionOf2(fn)`). The presenter only makes scopes: it never creates nor releases a view |
| `AbstractCubePresenter<A, S>` | Presenter of a place — `applyParameters`/`publishParameters`; knows no view: it hands the scope to the parent's slot |
| `ChildPresenter<A, O, S>` | Presenter of a segment with state of its own (a tab with its own load, a picker several screens host, a dashboard card), made by its owner — a place's presenter or another child — with no place (ADR 0098). Its own scope, events, actions, `Delivery`s and dialogs; the owner shows its scope in a prop of its own (`scope.tab.set(child.scope)`) and hands it its part in `applyParameters`/`publishParameters`. Released with its owner, its own children first; earlier with the owner's `releaseChild(child)` (after the commit inside a navigation); one a failed navigation made is released by its undo, so an owner that keeps it in a field checks `isReleased()` and makes it again. Its derived state is computed before its owner's. A presenter with no children pays nothing for them |
| `ScopeSlot` | Where a child presenter shows up in the parent: `setScope(scope)` puts the child's scope into a `Prop<Scope>` of the parent (`content`). Travels in the intent (`CubeIntent.setScopeSlot/getScopeSlot`) |
| `CubePlace` | Node of the place tree — name (unique in the tree), parent, path, presenter factory; the id grows with depth |
| `CubeIntent` | Encapsulates the destination (place) + typed parameters (query-string parsing): an enum by its lower-camel name or its `Coded` code (`getParameterAsEnum`); a list's order by its terms (`setSortParameter`, `getParameterAsSort`, ADR 0125); a page counted from 1, the first left out (`setPageParameter`, `getParameterAsPage`; `PageCount` of `framework-commons` keeps it within the list, ADR 0130); a day, a moment, a time as ISO text (`getParameterAsDate/DateTime/Time`, ADR 0131). Every presenter on the way gets the same intent, which names the navigation's target; `goesThrough(place)` says whether a place is on its path (ADR 0108) |
| `CubeKeys<A>` | Base of the app's key classes: one per place, declares the place and reads/writes the intent with typed accessors; `flip()` navigates to the place; `flipReplacing()` navigates with the address taking the place of the current history entry (save-then-open, a dialog closed, a redirect), as `CubeApplication.replaceHistoryEntry()` does for the next address an action publishes (a tab switched; ADR 0102); `flipReplacing(upTo)` also takes the place of the entries just before it under `upTo` (a record deleted from a dialog over it; `replaceHistoryEntries(upTo)`, ADR 0114) |
| `CubeNavigation<T>` | Engine that executes transitions: creates, reuses and destroys presenters |
| `Scope.dispatch` / `Scope.sync` | How a remote client's event reaches the scope: `dispatch(eventCode, formData)` runs the event the scope declares with that code (from the scope's own map: no reflection), and `sync(formData)` applies the form fields that go with the next event (`FieldProp`). A code the scope does not declare, an event no presenter bound or a value that does not decode is a `ClientInputException` (the client's mistake) |
| `Event`, `EventOf<T>`, `EventOf2<T, U>`, `EventOf3<T, U, V>`, `ScopeEvent` | An action a remote client fires, declared by the scope as the value of a final field, with its event code and the values it reads: `public final EventOf<Long> onOpenReceipt = eventOf(1, FormParam.asLong("p.purchaseId"));` (the scope's `event(code)`, `eventOf(code, param)`, `eventOf2(code, first, second)`; a code declared twice fails when the scope is made). The presenter binds it once, on the field: `purchases.onOpenReceipt.bind(this::onOpenReceipt)` (binding twice fails). The event guards itself: it runs in a turn of the actions of the application of its scope, found up the scope's owners when it runs (a row or a segment may be bound before it is set into a prop); a failure the body did not handle goes to the presenter's `onActionFailure` (by default `alertUnexpectedError`), a presenter already released runs nothing, and at the end the address is republished. `silentEvent(...)`/`silentEventOf(...)` declare one the view fires without the user (a measured size). An unbound event a view runs does nothing but log at debug. They implement `Action`/`ActionOf`/`ActionOf2`: the view runs them as any action (ADR 0045) |
| `FormParam<T>` | One value an event reads from the `formData`: field name + decoding (`asLong`, `asInt`, `asString`, `asDate`/`asDateTime`/`asTime` (ISO text; absent or `""` is `null`, one that is no real day or time does not decode), `asEnum(name, Type.class)` (absent or `""` is `null`), `asSort(name, Fields.class)` (`List<SortTerm<F>>`, `BALANCE:desc,NAME`), `file`/`files`, `of(name, conversion)`, `ciphered(name)` — a text the client ciphers with its connection's key, deciphered by `CubeApplication.decipherClientValue`, which only the remote host implements; views in the process pass the plain value) |
| `Delivery<T>` | A call off the turn of the actions with its answer in a turn of its own (`delivery(done, failed)` on the presenter, `start(call)`): a start or a `cancel()` inside a navigation waits for its commit (one that fails leaves a load on its way as it was; ADR 0168), a later start makes the earlier answers stale, a released presenter gets none; at most `MAX_DELIVERIES_RUNNING` calls of an application at once. The host places the call (`startOffTurn`) and the answer (`dispatch`); `deliveriesPending()` counts the answers to come, and a remote host tells its client (`"pending"`). A delivery made with `.reporting(progressed)` is a `Delivery.Reporting<T, P>`: its call gets a `Progress<P>` (`report(value)`, `wanted()`), and each report goes to `progressed` in a turn of its own, with the guards of the answer and none after it; reports that come before their turn are merged, the newest wins (ADR 0104). `Progress` is a `ProgressSink`: the call hands it to an action that reports (`actions().run(action, progress)`, `progress.from(map)` to turn the action's values into the presenter's), and the action's reports reach the presenter the same way (ADR 0116) |
| `ChosenFile`, `ClientFileException` | A file the user chose, as an event carries it (`FormParam.files(name)`, `FormParam.file(name)`): its id and what the client says of it — name, size, type —, a claim the presenter may refuse before reading anything. The presenter reads it off the turn of the actions, in a `Delivery`: `app.clientFile(file, limit)` (the whole file, refused when larger) or `app.clientFileHead(file, n)` (its first bytes), each a `ThrowingSupplier<byte[]>` that fails with a `ClientFileException` (`TOO_LARGE`, `UNREADABLE`, `GONE`, `UNSUPPORTED`). A remote host asks its client for the bytes (`requestClientFile`); a local host keeps the file the user chose with `keepClientFile(name, type, size, content)` and hands the view what to fire the event with (ADR 0103) |
| `Download`, `DownloadProp` | A file the presenter offers: `Download.of(name, type, bytes)`, or `Download.of(name, type, supplier)` for one read only when it is fetched; `.inline()` to open rather than save. Equal only to itself: each is one offer. A `Prop<Download>` is a link the user follows; the scope's `downloadProp()` is a file to save at once, which the host empties once it is fetched (a local view takes it with `setSilently(null)` and saves it itself), so it never saves twice |
| `Dialogs<M>`, `ConfirmScope<M>`, `AlertScope<M>`, `AlertSeverity` | The application's confirmations and alerts (ADR 0055): made once with where its scope goes (`new Dialogs<>(app, rootScope.dialog::set)`, over a kept prop of the root scope); a presenter asks with `confirm(this, message, answer)` or tells with `alert(this, severity, message)`. One on screen at a time, the others waiting in order; the answer comes in the turn of the event the view sends (`onYes`/`onNo`, `onClose`), guarded as an action of the presenter that asked, once, after the dialog left the screen; a released presenter gets none. A navigation accepted takes away every dialog asked before it; one asked inside a navigation comes once it is accepted, and one that fails asks nothing |
| `FieldProp<T>` | A field of a form, one declaration of the scope (ADR 0126): `field(FormParam.asString("street"), "")` goes with the page's next event, applied by `Scope.sync` before the event runs; `liveField(5, FormParam.asString("cep"), "")` goes at once, as a silent event with that code. The presenter binds a reaction only where it has one, `scope.cep.onInput(this::onCep)`: an action of the presenter, run only when the value changed. What the user typed is held with no redraw; what the presenter writes back goes out as any prop's change. A local view writes with `input(value)`, a remote one through its emitter's writer named by the field, which keeps the view's state of the field too (ADR 0127). A field holds a text, a number, a boolean, an enum, a day, a moment or a time (ADR 0131); a ciphered value is no field |
| `MarkedField<T, M>` / `FormChecks<M>` | A field that shows what is wrong with it, `markedField`/`markedLiveField`: its mark, `error`, a `Prop<M>` beside it on the wire as `"<field>Error"`. A form's checks, run as one by the presenter over its scope: `atOnce(field, rule)` marks a wrong value as soon as it is typed, `onSubmit(field, rule)` once the form was submitted; each input of a checked or `tracks`-ed field, after its reaction, marks again and makes the form changed (`changedIn(prop)` keeps it in a prop of the view's); `submit()`, `valid()`, `check()`, `reset()`, `markChanged()` (ADR 0132) |
| `DeclaredEvents` | The rest of the scope's remote contract, for the generator (a JVM tool): `of(scopeClass)` makes the scope with no arguments and reads which final field holds each event it declares (`Declared(field, code, params)`), and `fieldsOf(scopeClass)` its form fields (`DeclaredField(field, name, ciphered, live, code)`); a non-final field holding an event or a form field, or one held by no field, fails |
| `Scope`, `Prop<T>` | The state of a piece of screen that a presenter publishes: observed fields are `Prop`s (`prop(...)`); `set` of a different value requests the redraw by itself — through the updater the rendering technology installed (`setUpdater`, taken back with `clearUpdater`, which only clears it if it is still the same) or, while nothing draws the scope, through the owning scope that holds it in a `Prop`. A collection set into a prop is kept as an unmodifiable copy. `touch()` draws the prop again with the value it holds (a message shown again), which remotely sends that field alone; `Scope.changed()` draws the whole scope again, for what no prop holds (ADR 0056). `setSilently` is for the view that consumes a one-time display message while drawing; a failed navigation leaves what it wrote. What the user types is a `FieldProp` (`field`/`liveField`, ADR 0126), written with `input(value)`, which holds it with no redraw. `keptProp(...)` makes a prop a failed navigation does not take back (a notice). What a presenter keeps for itself is a prop of its own, `state(name, initial)` in the presenter: undone as any other, no part of the scope, sent to no client (ADR 0167). What a navigation starts or stops outside the props goes through `CubeApplication.afterCommit` (ADR 0039). In tests, `UndoProbe.install(app)` tries and undoes each navigation first and reports what did not come back exactly. Each scope drawn remotely declares `public static final String CLASS_ID` (the bridge protocol classId) |
| `ErrorProp<M>`, `ScopeError<M>` | The error a scope shows, in one prop: `public final ErrorProp<Message> error = errorProp("error");`. Its value is a `ScopeError` (`record ScopeError<M>(int code, M message)`), `null` while there is none; the presenter sets the code and the message together (`error.set(3, message)`, `error.clear()`), and the view reads `isSet()`, `code()` (0 when none) and `message()` (`null` when none). Remotely it goes as `"error": {"code": 3, "message": ...}`, or `null`; `ScopeError.fromWire(wire, messageOf)` reads it back on a Java client |
| `Action`, `ActionOf<T>`, `ActionOf2<T, U>`, `ActionOf3<T, U, V>` | Actions the view fires, stored as Scope fields; `NOOP`/`noop()` mark an action not yet bound (an action no remote client fires; one a client fires is an `Event`). The actions of one application run one at a time, in the order they arrive (`CubeApplication.runAction`); one waits for the user with `await(Answer)` |
| `PresenterBase` | Root interface: `commitComputedState()` (run by every rendering technology once per paint cycle) + `release()` |

---

## Utilities

| Class | Description |
|-------|-------------|
| `QueryStringBuilder` | Serializes `CubeIntent` parameters into a query string |
| `QueryStringParser` | Deserializes a query string into a `CubeIntent` |
| `ReflectArrayCompat` | Compatibility with reflection on arrays (TeaVM) |

---

## Maven Coordinates

```xml
<dependency>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-cube</artifactId>
    <version>2.0.0</version>
</dependency>
```
