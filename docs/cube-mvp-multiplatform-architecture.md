# Cube MVP — Multiplatform Presentation Architecture in Java

[Background](#background)  
[Core Requirements](#core-requirements)  
[The Technology Stack](#the-technology-stack)  
[Java and the Type System](#java-and-the-type-system)  
[Javalin — The HTTP Server](#javalin--the-http-server)  
[Architecture of the Reference Application](#architecture-of-the-reference-application)  
[Layered Perspective](#layered-perspective)  
[The Cube MVP Pattern](#the-cube-mvp-pattern)  
[State View](#state-view)  
[Control Structures](#control-structures)  
[Route Control — Places and Intents](#route-control--places-and-intents)  
[Access Control — Navigation Guards](#access-control--navigation-guards)  
[Class Diagram](#class-diagram)  
[View Compositions — Slots](#view-compositions--slots)  
[The View Layer — Five Independent Implementations](#the-view-layer--five-independent-implementations)  
[Remote Presentation — The Host/Shell Protocol](#remote-presentation--the-hostshell-protocol)  
[The Scope as a Serialization Contract](#the-scope-as-a-serialization-contract)  
[Conclusions](#conclusions)  
[Future Work](#future-work)

> This article explains how the architecture works and why it is shaped this way. To build an application on it, start with the [guides](../fontes/br.com.wdc.framework/docs/README.md): the [tutorial](../fontes/br.com.wdc.framework/docs/tutorial.md) builds one screen end to end, and the [glossary](../fontes/br.com.wdc.framework/docs/glossary.md) names every concept.

---

## Background

This project is the Java realization of the Hierarchical Passive View architecture defined in 2015 ([reference](https://docs.google.com/document/d/1Rcbt3gIjdX50j2gr2zqs9VqTQVg8527h9lOUF1xrhag/edit?tab=t.0#heading=h.3wkx7ie3r9yu)). WDC Cube Java v2 keeps the same presentation logic — the same Presenters, the same Scopes, the same business and navigation rules — and runs it on five completely independent frontend implementations:

| Implementation | Technology | Platforms |
|---|---|---|
| `view.remote / remote.shell.react` | React 19 + TypeScript + Spectrum Web Components (`@swc-react`) | Web (browser) |
| `view.remote / remote.shell.flutter` | Flutter + Dart | Web, Desktop, Mobile |
| `view.vaadin` | Vaadin 25 + Java | Web (server-side push) |
| `view.swt` | Eclipse SWT + Java | Native desktop (Windows, Linux, macOS) |
| `view.teavm` | TeaVM + Tauri 2 + Java | Web, Desktop, Android, iOS |

The central principle of the architecture is that the presentation layer knows nothing about which technology renders the interface. The view is a pluggable artifact — an implementation of a Java contract that receives a scope and reports actions.

This article describes the architecture, the problems it solves, what it brings of its own (especially the Remote Presentation protocol), and what remains as future work.

---

## Core Requirements

The following requirements guided the project's architectural decisions and make it possible to assess what has been achieved and what remains challenging.

**Navigation logic independent of the View library** ✅  
The navigation system based on `CubeNavigation`, `CubePlace` and `CubeIntent` is pure Java and references no UI technology.

**Maximize the portion of code committed only to long-lived technologies** ✅  
Java has existed for more than 30 years. The presentation layer — Presenters and Scopes — lives in a Maven module with no UI dependencies.

**Software construction model independent of the runtime environment** ✅  
The same presentation logic compiles and runs in the browser (React, TeaVM, Vaadin), on the desktop (SWT, Flutter, TeaVM/Tauri) and on mobile (Flutter, TeaVM/Tauri).

**Consistent representation of state in the browser URL** ✅  
The navigation system serializes the active state into the query string. The Remote Presentation protocol synchronizes the URL hash between shell and host.

**Accurate state restoration after F5** ✅  
Each implementation rebuilds the state from the URL in the `applyParameters` cycle. Remote mode uses the `appId` (session id) to reconnect to the server-side session.

**Test all navigation flows through mock views** ✅  
Views are created by each rendering technology from its own catalog (scope class → view factory); the presenters never see it. In tests, the mock application is one more technology: its catalog has a mock view for each scope class, and navigation runs without any UI.

**More than one implementation for the same view** ✅  
This is the main validation point of the architecture: five implementations coexisting on top of the same Presenters.

**Contracts and type systems for traceability** ✅  
Java offers static compile-time checking. Each view's constructor takes the scope type it draws (`new CartViewVaadin(app, (CartScope) s)` in the catalog), so a view reads the scope's typed fields and fires its typed actions.

**Managing the scope of state propagation in compositions** ✅  
Slots (`ScopeSlot`) are lambdas that encapsulate assigning a child's scope to a specific composition point of the parent, without exposing the parent Presenter.

**Technology-independent View composition** ✅  
The slot concept is technology-agnostic. Each view implementation handles the slot in its own way.

**Keeping complexity under control** ✅  
The Presenter hierarchy divides responsibilities. Each Presenter handles a fragment of the application's total state.

---

## The Technology Stack

The server-side technology stack — where the logic lives — is deliberately minimalist:

| Category | Technology | Version |
|---|---|---|
| Language | Java (Temurin/Microsoft) | 25 (the framework modules compile with release 21) |
| Build | Maven | 3.9+ |
| HTTP server | Javalin | 7.3.0 |
| Database | H2 2.6.260 (development) or PostgreSQL (the compose setup); the framework is not bound to one | |
| Data access | jOOQ | 3.21.10 |
| Serialization | Gson | 2.15.0 |
| Logging | SLF4J + Logback | 2.0.20 / 1.6.10 |
| Tests | JUnit | 4.13.2 |

Notably absent from this list is any dependency injection framework (Spring, CDI, Guice). Injection is done through a static `AtomicReference<T>` — a simple, transparent service locator. This choice removes a layer of magic that, in Spring-ecosystem applications, usually obscures the execution flow and makes instrumenting view factories harder.

### Java and the Type System

Java offers a robust static type system with native tooling support (global refactoring, symbol traceability, code navigation). Compile-time checking eliminates an entire class of integration errors between Presenter and View — if the Presenter type expected by the view implementation does not match the one declared by the system, the compiler rejects the build.

### Javalin — The HTTP Server

Javalin is a lightweight HTTP framework for Java/Kotlin. In this project it plays two distinct roles:

1. **REST API** (`framework.api.server`, `JavalinApiRoutes`) — publishes the application's actions under `/api`, called over HTTP by the client-side view implementation (TeaVM), whose presenters run in the browser ([ADR 0041](adr/0041-presenters-reach-the-server-through-actions.md)).
2. **WebSocket** (`view.remote / remote.host`) — the bidirectional channel of the Remote Presentation protocol. Each WebSocket connection is handled by a Virtual Thread (Java 21), allowing it to scale to thousands of simultaneous sessions without the overhead of traditional threading.

---

## Architecture of the Reference Application

The reference application is a simplified e-commerce system: **WDC Store**. It is deliberately functional — it supports login, browsing a product catalog, a cart and receipt generation — but kept small enough that the architecture is the focus, not business complexity.

The modules are organized into two groups:

**Framework** — a generic, reusable library:

| Module | Responsibility |
|---|---|
| `framework.dependencies` | The BOM: the versions of the framework modules and of their dependencies |
| `framework.commons` | Functional interfaces with checked exceptions, logging (`Log`), serialization, cryptography (`ChannelCrypto`), the client's language and time zone (`ClientLocale`), the scheduler (`ScheduledExecutor`, `ThreadScheduledExecutor`), the folding of text (`Words`), ISO texts (`IsoText`), sort terms (`SortTerm`), page counts (`PageCount`), utilities |
| `framework.domain` | Generic domain abstractions: `Repository`, `Page`, `Criteria`/`Criterion`, `Projection*` (values by `PV`), base exceptions, security contracts, `AppConfig`, `TransactionService` |
| `framework.persistence` | CMT-style transactions over a `DataSource`, JTA or plain JDBC (`TransactionServiceImpl`, `TransactionScope`) |
| `framework.jooq` | Declarative queries over jOOQ with JSON projection (`JsonQuery`, `JsonQueryBuilder`: `fetchAndCount`, `aggregate`, `distinctValues`), `CriterionTranslator`, `ChangedColumns` (an UPDATE of what changed), `NewColumns` (an INSERT of the fields it carries), `TransactionAwareConnectionProvider` |
| `framework.migration` | Schema migrations, each step once (`Migration`, `MigrationRunner`) |
| `framework.api` | The contract of the actions: `ApiAction`/`ActionContract`, `ActionRunner` and its REST implementation `HttpActionRunner`, `ApiError`/`ApiException`, `JsonCodec`/`Codecs`, `@JsonRecord`/`@JsonField`; the session actions and the client session (`api.session`); compiles to TeaVM |
| `framework.api.processor` | The annotation processor that writes each `@JsonRecord`'s codec at compile time, with no reflection ([ADR 0134](adr/0134-a-records-codec-is-generated-from-its-components.md)) |
| `framework.api.server` | Runs the actions on the server: `ApiCall`, `ApiRegistry`, `LocalActionRunner`, `ApiInvoker`, `ApiDispatcher`, `ApiTasks`, `JavalinApiRoutes`, `OpenApiWriter` |
| `framework.auth` | Sign-in and sessions on the server: `AuthenticationServiceImpl`, the session actions' implementations, the migration of their tables |
| `framework.cube` | Engine of the Cube MVP pattern: `CubeApplication`, `AbstractCubePresenter`, `Scope`/`Prop`, `CubePlace`, `CubeIntent`, `CubeKeys`, `Delivery`, `Dialogs` — no view concept: drawing a scope is up to each rendering technology |
| `framework.cube.session` | `SessionApplication`: an application with a signed-in user and the cycle of its session |
| `framework.cube.test` | Test support for presenters: `TestHost`, `TestViews`, `TestDialogs` |
| `framework.cube.remote` | The remote protocol: the host (`RemoteDispatcher`, `RemoteHosting`) and the client bridges (Java, TeaVM, TypeScript with its React and Solid sides, Flutter) |
| `framework.codegen` | The generators an application runs from its scripts: view contract, texts, design tokens, OpenAPI, jOOQ classes, with their guard checks; JVM only |

**WDC Store** (`br.com.wdc.store`) — the application itself:

| Module | Responsibility |
|---|---|
| `store.domain` | Domain models, repositories, query criteria |
| `store.persistence` | jOOQ (generated classes) |
| `store.api` | The actions the presenters call (`ProductQuery`, `PurchaseCreate`...): in the server's process, or over REST; the session actions (`SignIn`...) are the framework's |
| `store.api.impl` | One implementation per action, on the server, made for each call (`ApiCall`): who may take it, what it reaches |
| `store.presentation` | Presenters, Scopes, navigation — **technology-agnostic** |
| `store.view.*` | Five frontend implementations |

---

## Layered Perspective

```mermaid
graph TD
    subgraph Client["Clients (5 implementations)"]
        react["React 19 (browser)"]
        flutter["Flutter (mobile/desktop/web)"]
        vaadin["Vaadin (browser, server-side)"]
        swt["SWT (native desktop)"]
        teavm["TeaVM + Tauri (web/desktop/Android/iOS)"]
    end

    subgraph Presentation["Presentation Layer (Java — technology-agnostic)"]
        presenters["Presenters + Scopes"]
        navigation["Navigation System (Places, Intents, CubeNavigation)"]
    end

    subgraph Backend["Backend (Javalin + H2)"]
        rest["The actions over REST (/api)"]
        impls["Action implementations (store.api.impl)"]
        repos["Repositories (persistence.impl, jOOQ)"]
        db[("H2")]
    end

    react -->|"WebSocket (JSON delta)"| presenters
    flutter -->|"WebSocket (JSON delta)"| presenters
    vaadin -->|"Direct in-memory access + Server Push"| presenters
    swt -->|"Direct in-memory access"| presenters
    teavm -->|"Presenters in the browser, actions over REST"| rest
    presenters --> navigation
    presenters -->|"server-side hosts: actions in the process"| impls
    rest --> impls
    impls --> repos
    repos --> db
```

The separation is structural, not just conceptual: the `store.presentation` module has no dependency on any UI technology. It depends only on `framework.cube` and `framework.cube.session`, the actions' contract `store.api` and the text catalog `store.i18n` (plus the `jsr305` annotations); the domain stays on the server. Any technology capable of drawing a `Scope` — installing an updater on it and firing its actions — can be plugged in.

---

## The Cube MVP Pattern

Cube MVP is a variation of Passive View with two core principles:

1. **The View has access to the Scope, but not to the Presenter.** The Scope is a plain Java object with public fields (`Prop`s and actions) — the view state the Presenter publishes for its screen. The Presenter feeds the Scope's `Prop`s; setting a different value requests the redraw by itself.

2. **No cross-queries between Presenter and View.** The Presenter notifies the View through the Scope: a change in a `Prop` calls `update()` on the view that draws that scope. The View notifies the Presenter by firing the Scope's actions (the `onXxx` fields). These communications return no values.

The name "Cube" reflects the third dimension of the architecture: besides the Presenter/View axis, there is the **hierarchy** axis — Presenters are composed into a tree, each node responsible for a portion of the application's total state.

### The Presenter

Every navigable Presenter extends `AbstractCubePresenter<StoreApplication, XxxScope>` and is made with its Scope, which lives in its own file, next to it:

```java
// CartScope.java — the scope, read by the view for rendering. Each observed field is a Prop:
// set() compares with equals and, if it changed, requests a redraw — the presenter does not call update() afterwards
public class CartScope extends Scope {
    // classId of the bridge protocol: identifies the remote view that draws this scope
    public static final String CLASS_ID = "7eb485e5f843";

    // A row of the cart: a segment with its own view and actions (see below)
    public static class CartItemScope extends Scope { /* ... */ }

    public final ScopesProp<CartItemScope> rows = scopes("rows");
    public final Prop<Double> total = prop("total", 0.0);
    // The error shown, or none: a code and a Message (br.com.wdc.store.i18n), a catalog key and its arguments,
    // which each view translates
    public final ErrorProp<Message> error = errorProp("error");

    // Actions the view fires (the remote serializer ignores them): events the scope declares with the code a
    // remote client sends, each the value of a final field
    public final Event onBuy = event(1);
    public final Event onOpenProducts = event(3);
}
```

```java
public class CartPresenter extends AbstractCubePresenter<StoreApplication, CartScope> {

    public CartPresenter(StoreApplication app) {
        // made with its scope (the base's `scope`, typed): bound to the application from the first line
        super(app, new CartScope());
        // Bound once, on the field itself; the event guards itself: it runs in a turn of the actions, sends unhandled
        // failures to the app and republishes the address at the end. The scope dispatches event 1 to it (`Scope.dispatch`)
        this.scope.onBuy.bind(this::onBuy);
        this.scope.onOpenProducts.bind(this::onOpenProducts);
    }

    private void onOpenProducts() {
        new HomeKeys(this.app).flip();
    }

    // Called by the navigation engine when activating this Presenter
    @Override
    public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
        this.syncRows();   // brings scope.rows and scope.total in line with the cart

        // The parent puts the scope into one of its Prop<Scope>; the parent's view is the one that requests this scope's view
        new CartKeys(this.app, intent).showInParent(this.scope);
        return true;
    }

    // Action body: handles only the expected failures, no generic try/catch
    private void onBuy() {
        // business logic...
        this.scope.error.clear();   // the change already requests the redraw
    }
}
```

The Presenter never creates nor releases a view: it only feeds the scope and hands it to the parent through the slot. `framework.cube` has no view concept at all — the view belongs to the rendering technology, which keeps its own catalog (scope class → view factory) and map of live views; its `viewOf(scope)` creates the view the first time it is requested and installs it as the scope's updater (`scope.setUpdater(...)`), without the Presenter knowing which UI technology is in use. The scope's static `CLASS_ID` is the bridge protocol classId, and the scope dispatches a remote client's event (`scope.dispatch(code, formData)`) to the event it declares with that code (ADR 0045, 0080).

Every Presenter is navigable (`AbstractCubePresenter<A, S>`, managed by the navigation engine). A piece of the screen that does not need its own navigation — such as the products and purchases panels of the Home — **does not get a Presenter**: it is a **smaller scope**, declared as a public static inner class of the scope of whoever shows it:

```java
public class HomeScope extends Scope {

    public static class ProductsPanelScope extends Scope {
        public static final String CLASS_ID = "a1b2c3d4e5f6";

        public final Prop<List<ProductInfo>> products = prop("products");
        public final EventOf<Long> onOpenProduct = eventOf(1, FormParam.asLong("p.productId"));
    }

    public final Prop<ProductsPanelScope> productsPanel = prop("productsPanel");
    // ...
}
```

The `HomePresenter` binds the segment's events (`productsPanel.onOpenProduct.bind(this::onOpenProduct)`) and only puts it into the scope (`scope.productsPanel.set(productsPanel)`). The rendering technology chooses the view: the Home view requests the panel's view with its own `viewOf(scope)` while it draws, which creates it the first time from the technology's catalog. From then on, a change in the segment redraws only its own view (until then, it redraws the owner). When the Home view draws without it — the segment left the `Prop`, or the Home view itself was let go — the technology releases it. The remote host registers nothing: `RemoteViewImpl.forScope` makes a remote view for any scope, using its `CLASS_ID`. The view never knows the Presenter — it only reads the scope and fires its actions —, so one Presenter can orchestrate several segments without a class per segment.

In remote mode the segment is a view like any other: it has its own `classId`, its own dispatch of the events it declares, by code, and the parent references it by the view id (`"productsPanelViewId"`).

**List rows are segments too.** Each cart row is a `CartScope.CartItemScope`, with its own view and actions bound to the item itself (`onRemove`, `onModifyQuantity(quantity)` — the row does not send the product id back: it *is* the item). The `CartScope` declares its rows with `scopes()` (`ScopesProp<CartItemScope> rows`; a plain `prop` refuses a list of scopes), which the serializer writes as `"rowsViewIds": [...]`, in order. The `CartPresenter` reuses the row by product id while the item stays, creates the row for a new item (the view is born when the cart requests it), and drops the row of an item that left from the list — the cart's view, drawing without it, releases its view; changing a quantity redraws only that row, and the total (`CartScope.total`) comes from the server.


**A piece with state of its own is a child presenter.** A segment has no state of its own: the owner fills it and binds its events. A tab with its own load, a picker several screens host or a card of a dashboard has state, loads and dialogs that do not belong in the owner, and is no destination either: switching tabs must not change the face. It is a `ChildPresenter` (ADR 0098), made by its owner:

```java
public final class RecordPresenter extends AbstractCubePresenter<MyApplication, RecordScope> {

    private HistoryTab history;

    @Override
    public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
        if (history == null || history.isReleased()) {
            history = new HistoryTab(this); // its own scope, events and loads
        }
        history.show(keys.recordId());
        scope.tab.set(history.scope);
        ...
    }
}
```

The owner decides which children exist and which one is shown, and hands each its part; the view draws the child's scope as it draws a segment's. A child is released with its owner, its own children first, or earlier when the owner calls `releaseChild(child)` (after the commit, inside a navigation). The undo of a failed navigation releases the children it made, so an owner that keeps one in a field makes it again when `isReleased()`. A child's derived state is computed before its owner's.

---

## State View

The reference application has 8 *places* organized in 4 hierarchical levels:

```mermaid
graph TD
    ROOT["ROOT"]
    ROOT --> OPEN["OPEN<br/><small>guard: if authenticated → RESTRICTED</small>"]
    ROOT --> RESTRICTED["RESTRICTED<br/><small>guard: if not authenticated → OPEN</small>"]
    OPEN --> LOGIN["LOGIN<br/><small>login</small>"]
    RESTRICTED --> HOME["HOME<br/><small>home</small>"]
    HOME --> PRODUCT["PRODUCT<br/><small>product?pr-id=N</small>"]
    HOME --> CART["CART<br/><small>cart</small>"]
    HOME --> RECEIPT["RECEIPT<br/><small>receipt?rc-id=N</small>"]
```

An address is the name of the deepest place plus its query string (`CubeIntent.toString()`); place names are unique in the tree, so the path comes from the tree, not from the address. States are additive. The address `product?pr-id=42` implies the chained activation of `RootPresenter → RestrictedPresenter → HomePresenter → ProductPresenter`. Each Presenter in the chain receives the intent and extracts the parameters that concern it.

The dynamic part of the URL — the query-string parameters — is encapsulated in `CubeIntent`, and each place reads and writes it through a typed keys class (`XxxKeys`, built on the framework's `CubeKeys`):

```java
// Navigate to the detail of product 42, starting from the current state
new ProductKeys(app)
        .withProductId(42L)
        .flip();
```

**Each place has a keys class, which declares the place** from the place of the keys it extends — the class tree is the place tree, and the path to a place is given by it:

```java
public class HomeKeys extends RestrictedKeys {
    public static final String PREFIX = "hm";
    public static final CubePlace PLACE = RestrictedKeys.PLACE.child("home", HomePresenter::new);
    // ...
}

public final class ProductKeys extends HomeKeys {
    public static final String PREFIX = "pr";
    public static final CubePlace PLACE = HomeKeys.PLACE.child("product", ProductPresenter::new);

    private static final class P {
        static final String PRODUCT_ID = PREFIX + "-id";   // only this class knows the name
    }

    public Long productId() { /* above 0, or null: the address comes from outside, the getter never throws */ }
    public ProductKeys withProductId(Long id) { /* null (or the default) removes the name from the address */ }
}
```

- **Two-letter prefix per class**, unique within the application; every name it declares starts with it (`pr-id`). `PlaceKeysTest` checks this.
- **A child place inherits the parent's getters** to read what the upper levels passed down; the only name deliberately reused is the composition slot (`showInParent` reads it, `withParentSlot` offers it).
- **Without an intent, the keys start from the current state** (`app.newIntent()`); inside `applyParameters`, a redirect uses the in-flight intent: `new HomeKeys(app, intent).flip()`.
- A place declared in a static field only enters the tree when its class loads; that is why `StoreApplication.PLACES` lists them all.

---

## Control Structures

### Route Control — Places and Intents

The `CubeNavigation` navigation engine performs transitions between states as follows:

1. For each `CubePlace` on the path to the destination (`place.getPath()`, from the root down), it checks whether an instance of the corresponding Presenter already exists.  
2. If not, it instantiates one through the place's factory.  
3. It invokes `applyParameters(intent, initialization, deepest)` on each Presenter in the chain, in hierarchy order.  
4. It invokes `release()` on the Presenters that are not part of the active state, in reverse order (from deepest to shallowest).  
5. It calls `app.updateHistory()` so the host republishes the address. Inside a navigation it does not: the navigation publishes when it ends.

#### Drawing

- The engine draws nothing. Each `Prop` a presenter changes asks for the redraw of the view that draws its scope.
- `commitComputedState()` gives every presenter a chance to bring its derived state in line, once per paint cycle, before the dirty views are drawn: in each technology's flush (Vaadin, SWT, teavm.web) and in the remote host before it writes the dirty scopes. It runs in a turn of the actions, like all presenter code, so what it changes is painted in the same cycle.
- While an action holds the turn, the remote host writes what changed at once, and the derived state in the write after the action.
- The address a remote write carries is the one the application published in the turn (`publishParameters` is presenter code too). A remote write never carries a screen half built by a navigation.

#### One action at a time

- Every guarded action runs inside `CubeApplication.runAction`, and the actions of one application run one at a time, in the order they arrive.
- An action that starts while another waits on I/O waits for it. An action that runs another on the same thread runs it at once.
- An action that waits for the user (an "Are you sure?" dialog) waits with `CubeApplication.await(answer)`, which lets the other actions run meanwhile, the click that answers among them. A navigation cannot wait so.

When navigating from `product?pr-id=5` to `cart`, the sequence is:

- `applyParameters` invoked for `Root`, `Restricted`, `Home`, `Cart`  
- `release()` invoked for `Product`  

Presenters shared between the previous state and the new one are not recreated — they are only notified with `applyParameters(intent, false, ...)`.

#### A failed navigation is undone

In short: when an `applyParameters` throws, everything the navigation changed comes back exactly as it was, and no `applyParameters` runs on the way back, so no guard can lead elsewhere.

How it works:

1. While the navigation runs, each prop it changes keeps its first value in the navigation's journal (`PropJournal`). The composition lives in props too, since a slot puts the child's scope into a prop of the parent.
2. On failure, the presenters the navigation created are released, leaves first.
3. Every prop gets its first value back, and is drawn again when that differs from the current one. The slot is given back.
4. The failure is thrown to the caller. What failed on the way back (the history, a redraw) is suppressed in it, and every prop is given back regardless.

What it asks of the code:

- What a navigation changes in a reused presenter lives in props.
- What a navigation starts or stops outside the props (a timer, a subscription, a load) goes through `CubeApplication.afterCommit`, which runs it once the navigation is accepted and never when it fails.
- What the user typed meanwhile in a form field (`FieldProp`) stays, and so do kept props (`Scope.keptProp`: a notice).
- A prop keeps a collection as an unmodifiable copy, and a prop changed on another thread while a navigation runs is refused.
- In tests, `UndoProbe.install(app)` tries and undoes each navigation before it runs, and reports what did not come back exactly (a private field, a value changed in place).

Limits: past ten chained redirects, the navigation fails with `IllegalStateException`. An accepted navigation keeps the slot until its listeners, its history and its effects ran; a navigation asked meanwhile on its thread runs after them, and one asked from another thread waits. See [ADR 0037](adr/0037-a-failed-navigation-is-undone-not-walked-back.md), [ADR 0039](adr/0039-what-a-failed-navigation-cannot-undo-waits-for-its-commit.md) and [ADR 0057](adr/0057-a-navigation-finishes-whole-before-the-next-one-and-its-failures-go-together.md).

### Access Control — Navigation Guards

`OpenPresenter` and `RestrictedPresenter` act as guards. Each one checks a condition at the start of `applyParameters` and, if it is not met, redirects to another state:

```java
@Override
public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
    if (this.app.getSubject() != null) {
        // User already authenticated — redirect to the restricted area
        new RestrictedKeys(this.app, intent).flip();
        return false;
    }
    // Continue normal navigation...
    return true;
}
```

Returning `false` interrupts the navigation chain — the deeper Presenters are not activated.

---

## Class Diagram

```mermaid
classDiagram
    class CubeApplication {
        +flip(place, intent) boolean
        +newIntent() CubeIntent
        +flip(String address) boolean
    }

    class CubePresenter {
        <<interface>>
        +applyParameters(intent, init, deepest) boolean
        +publishParameters(intent)
    }

    class AbstractCubePresenter~A, S~ {
        +app: A
        +scope: S
        +scope() Scope
        +isReleased() boolean
    }

    class Scope {
        <<abstract>>
        #prop(initial) Prop
        +setUpdater(updater)
        +clearUpdater(updater)
        +dispatch(eventCode, formData)
        +sync(formData)
        #field(param, initial) FieldProp
        #liveField(code, param, initial) FieldProp
        #markedField(param, initial) MarkedField
    }

    class Prop {
        +get() T
        +set(value)
    }

    class ScopeSlot {
        <<interface>>
        +setScope(scope)
    }

    class CubePlace {
        +root(name, factory)$ CubePlace
        +getId() int
        +getName() String
        +getParent() CubePlace
        +child(name, factory) CubePlace
        +getPath() List
        +getRoot() CubePlace
    }

    class CubeIntent {
        +setParameter(key, value)
        +getParameterValue(key) Object
        +getScopeSlot(name) ScopeSlot
        +setScopeSlot(name, slot)
    }

    CubePresenter <|.. AbstractCubePresenter
    AbstractCubePresenter --> Scope : scope
    CubePlace --> CubePresenter : instantiates
    CubeIntent --> ScopeSlot
    ScopeSlot --> Scope : receives
    CubeApplication --> AbstractCubePresenter : holds
```

The application is a graph of `AbstractCubePresenter` instances. Each instance knows only its own Scope (the `scope` field, given when it is made: `super(app, new CartScope())`). There is no view in the diagram on purpose: the view of each Scope is created by the rendering technology, from its own catalog, the first time it is requested, and it reaches the Scope only through the updater it installs (`setUpdater`, taken back with `clearUpdater`). The Presenter never references a view.

---

## View Compositions — Slots

A slot is a composition point declared by the parent Presenter that lets a child Presenter fit into the scope tree without direct coupling between them.

```java
// HomeScope holds the child Presenter's scope (product, cart, receipt)
public final Prop<Scope> content = prop("content");

// HomePresenter declares a content slot
private final ScopeSlot contentSlot = this::setContent;

private void setContent(Scope content) {
    this.scope.content.set(content);   // redraws only if it changed
}
```

The `contentSlot` slot is registered in the `CubeIntent` before moving on to the child Presenter:

```java
@Override
public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
    // ...
    if (!deepest) {
        // Propagate the slot to the child Presenter
        new HomeKeys(this.app, intent)
                .withParentSlot(this.contentSlot);
    }
    return true;
}
```

The child Presenter receives the slot and uses it to fit in:

```java
// ProductPresenter receives the slot and hands over its scope; a parent that offers none fails, naming the place
new ProductKeys(this.app, intent).showInParent(this.scope);
```

The parent view requests the view of whatever scope is there — its own `viewOf(scope.content.get())`, while it draws — regardless of which child Presenter put it there. The host only draws the root Presenter's scope (`app.viewOf(getRootPresenter().scope)`); every other view is requested by the view that holds the scope, and a held view it no longer requests is released. Until a scope gets a view, a change in it redraws the owner (the scope that holds it in a `Prop` adopts it); after that, only its own view. In remote mode, a `Prop<Scope>` field goes out in the JSON as `"<field>ViewId"` (`content` → `"contentViewId"`). This mechanism works identically in all five view implementations.

---

## The View Layer — Five Independent Implementations

### What a View Is

`framework.cube` has no view type: a view is whatever a rendering technology draws a Scope with — a Vaadin component, an SWT composite, a DOM element, a remote view. Each technology has its own base class (`AbstractViewVaadin`, `AbstractViewSwt`, `AbstractViewTeaVM`, `RemoteViewImpl`), its own catalog (scope class → view factory) and its own map of live views. What it needs from the Scope is the updater hook: `scope.setUpdater(...)` when it starts drawing the scope, `scope.clearUpdater(...)` when it stops.

### The Lifecycle of a View

1. Someone requests a scope's view with `viewOf(scope)` — the host, for the root scope, or the view that holds the scope in a `Prop`, while it draws. The first time, the technology's catalog instantiates the view with `(app, scope)`, installs it as the scope's updater, and it is drawn once.  
2. The view stores a reference to the application and to the Scope — never to the Presenter.  
3. When the updater is called (a `Prop` of the scope changed), the view is marked dirty; its next drawing reads the Scope's fields and reconciles the interface.  
4. When the user interacts, the view fires the Scope's `onXxx` action, which the Presenter bound.  
5. When the view that held it draws without requesting it (the scope left the `Prop` — a navigation replaced the content, a row left the list), and no other view holds it, the technology releases it: the updater is taken back, the widget goes away (component removed, composite disposed, element removed from the DOM; the remote host tells the client with `releasedViews`), and the views it held are released in turn. The Presenter takes no part.

### The Implementations

**view.swt** — Native desktop implementation with Eclipse SWT (Windows, Linux, macOS). Each view extends `AbstractViewSwt` and uses the declarative `SwtDom` DSL to build compositions. `update()` only marks the view dirty (`app.markDirty(this)`); a render timer on the UI thread (`Display.timerExec`) flushes the dirty views by calling their `doUpdate()`. The view reads the scope through a supplier that the factory in the application's catalog wires, together with the actions (`StoreSwtApplication`):

```java
var cartView = app.onUiThread((CartScope s) -> {
        var v = new CartViewSwt(app); v.scopeSupplier = () -> s;
        v.onOpenProducts = s.onOpenProducts::run; v.onBuy = s.onBuy::run;
        v.rowViews = () -> s.rows.get().stream()
                .map(app::viewOf)
                .filter(Objects::nonNull)
                .toList();
        return v; });
```

```java
public class CartViewSwt extends AbstractViewSwt {

    public Supplier<CartScope> scopeSupplier;
    public Runnable onOpenProducts;
    public Runnable onBuy;
    /** The rows' views, in the cart's order: each row is a view of its own ({@link CartItemViewSwt}). */
    public Supplier<List<AbstractViewSwt>> rowViews;

    @Override
    public void doUpdate() {
        // ... first render ...
        var scope = this.scopeSupplier != null ? this.scopeSupplier.get() : null;
        var rows = new ArrayList<Composite>();
        for (var rowView : this.rowViews.get()) {
            // Held in this drawing: a row view not held again is released after it
            rows.add(this.hold(rowView).getElement());
        }
        // ... toggles the empty/filled cards, syncs the error banner, the rows and the total
    }
}
```

**view.vaadin** — Browser implementation via Vaadin Flow (server-side push). Vaadin manages the Atmosphere transport (WebSocket/Long Polling) and the reconciliation of components in the DOM. The application flushes the dirty views inside `ui.access()` to guarantee thread safety on updates:

```java
public class CartViewVaadin extends AbstractViewVaadin<CartScope> {

    // The drawn scope lives in the base class's scope field
    public CartViewVaadin(StoreVaadinApplication app, CartScope scope) {
        super("cart", app, scope, new VerticalLayout());
    }

    @Override
    public void doUpdate() {
        // ... first render ...
        var rows = this.scope.rows.get();
        this.syncRows(rows);
        // ... toggles the empty/filled panes and updates the total from this.scope.total.get()
    }
}
```

**view.teavm** — The Java views are compiled to JavaScript by the TeaVM plugin. In the browser, the result is a complete SPA. For desktop, Android and iOS, the SPA is packaged in a WebView via Tauri 2 (Rust). The views extend `AbstractVDomView` and implement `render()` returning a `VNode` tree; the cart delegates the tree to a `CartSharedView` (in `teavm.commons`) and wires the scope's actions into it:

```java
public class CartView extends AbstractVDomView<CartScope> {

    private final CartSharedView shared;

    public CartView(StoreTeaVMApplication app, CartScope scope) {
        super("cart", app, scope);

        this.shared = new CartSharedView();
        this.shared.scopeSupplier = () -> scope;
        this.shared.onBack = () -> safeAction("Back", scope.onOpenProducts::run);
        this.shared.onBuy = () -> safeAction("Buy", scope.onBuy::run);
        // The rows are views of their own (CartItemView): the cart lays their elements out in its order
        this.shared.rowElements = () -> scope.rows.get().stream()
                .map(row -> this.viewOf(row) instanceof AbstractViewTeaVM<?> v ? v.getElement() : null)
                .filter(Objects::nonNull)
                .toList();
    }

    @Override
    protected VNode render() {
        return shared.renderTree();
    }
}
```

**view.remote / remote.shell.react** — React shell in TypeScript. Each view is a `BaseViewClass` of the emitter the contract generates for its scope (one file per scope, `generated/contract/...`), registered under that emitter: it renders the scope received over WebSocket, typed by the emitter's state, and sends events back through the emitter, bound to it as `send`. A row is a view of its own, created from its vsid:

```tsx
import { CartEmitter } from "@root/generated/contract/presenter/restricted/cart/CartScope"

// this.scope is the CartState: rowsViewIds, total, error ({code, message}, translated with tm(...))
export default class CartView extends BaseViewClass<CartEmitter> {
  override render({ className }: ViewProps) {
    const rows = this.scope.rowsViewIds ?? []
    // ... header, error banner, empty state ...
    return (
      <div className={className}>
        {rows.map((rowId) => (
          <React.Fragment key={rowId}>{bridge.createView(rowId)}</React.Fragment>
        ))}
        {/* ... total, "Continue shopping" (emitBack) and "Checkout" (emitBuy) buttons ... */}
      </div>
    )
  }

  readonly emitBack = () => this.send.onOpenProducts()

  readonly emitBuy = () => this.send.onBuy()
}

// index.tsx
bridge.register(CartEmitter, CartView)
```

**view.remote / remote.shell.flutter** — Flutter shell in Dart. The same WebSocket protocol, but with Flutter widgets for rendering; each view is a `BaseView` whose `State` reads the `scope` map through the generated state class and sends events through the generated emitter:

```dart
class CartView extends BaseView {
  const CartView({super.key, required super.vsid});

  static const viewId = CartEmitter.classId;

  @override
  State<CartView> createState() => _CartViewState();
}

class _CartViewState extends BaseViewState<CartView> {
  late final send = CartEmitter(this);

  @override
  Widget build(BuildContext context) {
    final state = CartState(scope);
    final rows = state.rowsViewIds ?? const <String>[];
    final total = state.total ?? 0.0;
    return PageCard(
      children: [
        ...rows.map(slot),
        // ... total (formatCurrency(total)), "Continue shopping" and "Checkout" buttons
      ],
    );
  }

  void _emitBack() => send.onOpenProducts();
  void _emitBuy() => send.onBuy();
}
```

---

## Remote Presentation — The Host/Shell Protocol

The Remote Presentation protocol transfers scopes and receives events, making the client a thin shell with no business logic.

### Analogy with Remote Desktop

The protocol is analogous to a Remote Desktop, but it operates on the application's data layer instead of pixels. The server holds all the logic — Presenters, scopes, business rules, navigation. The client renders serialized scopes and sends interaction events back.

```mermaid
sequenceDiagram
    participant Shell as Shell (React/Flutter)
    participant WS as WebSocket
    participant Host as Host (Java/Javalin)
    participant Presenters as Presenters + Scopes

    Shell->>WS: CONNECT /dispatcher/{route}
    Shell->>WS: handshake { protocol: 3, appId, clientKey, path, requestId, newPage }
    WS->>Host: onMessage (the session proven)
    Host->>Presenters: initialize session
    Host->>WS: { initial dirty views }
    WS->>Shell: render scopes

    Shell->>WS: { requestId, event:["<vsid>:<eventCode>"], "<vsid>": formData }
    WS->>Host: onMessage
    Host->>Presenters: syncClientToServer() → submit()
    Presenters->>Presenters: logic + navigation
    Host->>WS: { dirty scopes (only the modified ones) }
    WS->>Shell: reconcile affected views
```

### Channel Security

The protocol implements session encryption in two layers:

1. **A key per connection**: every WebSocket connection starts with a handshake in which the shell and the host exchange ephemeral ECDH P-256 public keys, with the protocol version; both derive the connection's AES-256 key with HKDF-SHA256, salted with the session id. No long-lived ciphering key exists, so a recorded connection cannot be deciphered later. A shell the host does not speak is refused and told it is out of date.
2. **AES-GCM values**: after the handshake, the sensitive values (client storage, `p.password`) travel encrypted with the connection key, each with a random IV of its own.

Additionally, the session id (`appId`) and the navigation address (the `sign` parameter) are signed with HMAC-SHA256 under a key only the server has (in the WDC Store, derived from `security.jwt.secret`), preventing a client from forging a session or navigating to places it was not granted. Before the upgrade the host refuses an `Origin` it does not know, and, with `[server] requireTls`, one that did not come over TLS; a client address has a limit of live sessions and of inits a minute, and a socket 10 s to send its handshake ([ADR 0118](adr/0118-a-socket-proves-its-session-in-the-handshake-and-the-host-guards-the-upgrade.md)). See [bridge-skeleton-protocol.md](bridge-skeleton-protocol.md) for the wire-level details.

### Delta Serialization of Scopes

A crucial property of the protocol is that only what changed is sent in each cycle: the scopes that changed (*dirty*), and of each one only the props that changed. Each scope drawn for a client has a `RemoteViewImpl` whose `update()` marks it dirty (`app.markDirty(this)`) — and a `Prop` change calls `update()` on the view that draws the scope. Each change also stamps the prop with a tick of a clock of changes (`Prop.changedAt()`); the view remembers the tick of its previous write, and writes the scope whole the first time and, after that, as a patch with only the props stamped since ([ADR 0040](adr/0040-a-scope-goes-as-a-patch-of-what-changed.md)).

The Scope is serialized by the framework's `ScopeSerializer`, which writes the scope's props, each by the name it was declared with. Whole:

```json
{
  "#": "7eb485e5f843:3",
  "rowsViewIds": ["c8a1f0e2b7d4:4", "c8a1f0e2b7d4:5"],
  "total": 99.8
}
```

After one more item in the cart, as a patch:

```json
{ "#": "7eb485e5f843:3", "~": true, "total": 149.7 }
```

The `"#"` field is the `instanceId` (`"<CLASS_ID>:<n>"`) that binds the JSON scope to the corresponding view instance in the shell; `"~": true` marks a patch, which the shell merges into what it has (a `null` removes the field). A `null` value (here, `error`, while there is none) is omitted from the whole scope; an error goes as `{"code": ..., "message": ...}`; a `Message` goes as `{"key": ..., "args": {...}}` — an argument a string (a number, a date, a date-time in a plain form the shell formats in the user's language) or a nested message alike, [ADR 0042](adr/0042-message-arguments-are-typed.md) — and the shell translates it with its generated catalog; each row is a view of its own, sent as its own scope. The whole scope goes again when the presenter calls `update()` (something changed inside a value, which no prop saw) and when the client may have lost what it had (a reconnection).

### Virtual Threads for Scalability

Each WebSocket session is managed by a Virtual Thread (Java 21). Unlike platform threads, Virtual Threads are lightweight enough to allocate one per active session — the server can hold thousands of simultaneous sessions without the overhead of traditional thread pools.

---

## The Scope as a Serialization Contract

Besides being what the view reads for rendering, the `Scope` serves as the serialization contract for remote mode.

The `Scope` does not implement serialization: its fields are `Prop`s (and the actions, plain fields). Serialization is done exclusively by the framework's `ScopeSerializer`:

- Writes every prop the Scope declares (`Scope.props()`), by its name, without reading the class; the events and the actions are no props and do not go
- What a presenter keeps for itself is no prop of the Scope: it is a field of the presenter, made with `state(name)`, which a failed navigation takes back and no client gets ([ADR 0167](adr/0167-what-a-presenter-keeps-for-itself-is-its-own-state.md))
- Writes a `Prop` as its value; omits `null` values and blank top-level strings
- Injects `"#": instanceId` as the first field of the JSON object, and `"~": true` after it in a patch
- In a patch, writes only the props changed since the view's previous write; a field that went away goes as `null`
- Serializes a `Scope` field as `"<name>ViewId": vsid` and a list of scopes as `"<name>ViewIds": [vsid, ...]` (reference by ID)
- Writes a `MarkedField`'s mark beside it, as `"<name>Error"`
- Writes an enum by its name, a day, a moment and a time as one ISO text each with the seconds always written (`IsoText`), and a `Download` as an address signed for the session
- Supports primitives, `String`, collections, `Map`, `Record` and POJOs with public fields; a presenter, the application, a scope inside a value or a value that leads back to itself fails, naming the prop

The `Scope` itself never implements serialization logic — that is the framework's responsibility, not the application code's.

---

## Conclusions

The architectural model has proven robust over a decade of significant technological evolution — and, more importantly, it has expanded into domains that were initially future work.

The principles that proved most durable:

**The Presenter hierarchy as the unit of modularity.** Dividing the application state into hierarchical Presenters keeps complexity localized. Adding a new module means creating a new Presenter and its keys class (which declares the place), listing it in `StoreApplication.PLACES` and implementing a view in each technology of interest — without touching the rest of the application.

**The Scope as the boundary between logic and presentation.** The Scope is at once simple (public Java fields) and powerful (automatic serialization, incremental diff in remote mode). It solves the data transfer problem without creating separate value transfer objects — the same object serves the Presenter to feed the view and the remote protocol to transmit it.

**The slot as a coupling-free composition mechanism.** The slot isolates the parent Presenter from the child. The parent does not know which type of child Presenter will be in the slot — only that it will receive a `Scope`. The child does not know which part of the parent screen it will be in.

**The view catalog as an extension point.** Each rendering technology's catalog (scope class → view factory) is the only point of variability between view implementations. Registering other factories per scope class is enough to swap the entire UI layer — and the remote host does not even register: `RemoteViewImpl.forScope` draws any scope by its `CLASS_ID`. Since the technology also decides when a view goes away, the presentation layer carries no view lifecycle at all.

The **Remote Presentation mode** is the central innovation: it demonstrates that the separation between presentation logic and rendering is not just a good architectural practice — it is a physical property of the architecture. The Presenter genuinely does not know where the view runs: it may be a local process in the same JVM, a browser thousands of miles away, or a mobile device connected over WebSocket.

The choice of Java was decisive. The static type system eliminates an entire class of integration errors and makes the code more traceable. The JVM platform, with Virtual Threads, allows remote mode to scale at a viable computational cost. The Maven build produces deterministic results. And the longevity of the language ensures that code written today will still be understandable in 2036.

---

## Future Work

- **Dynamic module loading**: the architecture supports the concept, but there is no reference implementation for lazy loading of Java modules in remote mode.  
- **Persistent drafts**: the application instance in the backend may be discarded for several reasons — server restart, closing and reopening the page, session expiration. On resuming, the Presenter could use an identifier present in the URL to fetch previously saved draft data from external storage (database, Redis, etc.). To the user, it would be imperceptible that this is a new application instance in the backend — the form state would be preserved exactly as it was left.  
- **Porting remote mode to other environments**: the host/shell protocol is documented well enough to be implemented in Swift (native iOS) or Kotlin (native Android) without Flutter.  
