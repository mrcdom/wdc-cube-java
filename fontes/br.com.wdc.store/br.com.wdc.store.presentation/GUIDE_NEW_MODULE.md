# Guide: How to Create a New Module (Feature)

This document explains, step by step, how to add a new feature to the WDC Store system using the Cube MVP pattern. As an example, we will create a fictional **"Wishlist"** module.

## Overview

Creating a new module involves changes in **3 layers**, and a fourth when it needs data of its own:

| Layer | Maven module | What to create |
|--------|-------------|-------------|
| **API** (if it needs data) | `br.com.wdc.store.api`, `br.com.wdc.store.api.impl` | The actions, their records and errors; their implementations on the server |
| **Presentation** | `br.com.wdc.store.presentation` | Presenter, Scope, DTOs |
| **Skeleton** (remote contract) | `br.com.wdc.store.presentation` | `CLASS_ID` in the Scope + an event code on each action (`remote.host` registers nothing) |
| **React Client** (frontend) | `remote.shell.react` | React component + registration |

---

## Step 1 — Presentation: Create the Presenter and Scope

### 1.1 Create the package structure

```
presenter/restricted/wishlist/
├── WishlistPresenter.java
├── WishlistScope.java
├── WishlistKeys.java
└── structs/
    └── WishlistItem.java         (DTOs, if any)
```

### 1.2 Create the Scope

The Scope defines what the view displays and what it triggers. It lives in its own file, next to the presenter, with the bridge protocol `CLASS_ID`, one `Prop` per observed field, and one action per view gesture. A scope that only exists inside it (a panel, a list row) is a public static inner class of it:

```java
package br.com.wdc.store.presentation.presenter.restricted.wishlist;

public class WishlistScope extends Scope {

    // Bridge protocol classId: the remote host draws this scope with the remote view of this id
    public static final String CLASS_ID = "d1e2f3a4b5c6";

    // Observed fields: set() with a different value requests the redraw on its own
    public final Prop<List<WishlistItem>> items = prop(List.of());
    public final ErrorProp<Message> error = errorProp();   // a code and a br.com.wdc.store.i18n.Message (a catalog key and its arguments), or none

    // Actions the view triggers: events with the code a remote client sends and the form data they read (Step 3.2),
    // each the value of a final field — the presenter binds them in the constructor
    public final EventOf<Long> onRemoveItem = eventOf(1, FormParam.asLong("p.itemId"));
    public final Event onOpenProducts = event(2);

}
```

There is no serialization to write: on the remote host the `ScopeSerializer` writes the scope via reflection — `"#"` (the view id) first, then the value of each `Prop` under the field name (structs with public fields become objects, lists become arrays, blank text is omitted). Actions are left out: the client triggers them by event code. A field that holds another scope is written as `"<field>ViewId"`, and a list of scopes, declared with `scopes()` (`ScopesProp`), as `"<field>ViewIds"`. After the first write, only the props that changed go (a patch, `"~": true`), which the remote shells merge into what they have.

### 1.3 Create the Presenter

The presenter contains the presentation logic. Extend `AbstractCubePresenter<StoreApplication, WishlistScope>`, made with its scope:

```java
package br.com.wdc.store.presentation.presenter.restricted.wishlist;

import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.ScopeSlot;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeKeys;

public class WishlistPresenter extends AbstractCubePresenter<StoreApplication, WishlistScope> {

    // Slot received from the parent presenter (HomePresenter → contentSlot)
    private ScopeSlot ownerSlot;

    public WishlistPresenter(StoreApplication app) {
        // Made with its scope — read by the view (local or remote); its skeleton dispatches the events it declares
        super(app, new WishlistScope());
        // Each event the scope declares is bound once, on the field itself, to a method of the presenter
        this.scope.onRemoveItem.bind(this::onRemoveItem);
        this.scope.onOpenProducts.bind(this::onOpenProducts);
    }

    // :: Events — the methods the constructor binds, each named like its event

    private void onRemoveItem(Long itemId) {
        // business logic...
        this.loadItems();
    }

    private void onOpenProducts() {
        new HomeKeys(this.app).flip();
    }

    // :: Cube API

    @Override
    public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
        // Read on every call: a reused presenter goes wherever the parent puts it on each navigation
        this.ownerSlot = new WishlistKeys(this.app, intent).parentSlot();
        if (initialization) {
            this.loadItems();
        }

        // The parent puts the scope in its Prop<Scope> content; the parent's view requests this scope's view
        this.ownerSlot.setScope(this.scope);
        return true;
    }

    // :: Data load

    private void loadItems() {
        // The new list requests the redraw (the view will be marked dirty and sent to the frontend)
        this.scope.items.set(this.app.actions()
                .run(new WishlistQuery())
                .entries()
                .stream()
                .map(WishlistItem::of)
                .toList());
    }
}
```

**Key points:**
- The presenter **does not create a view**: it hands the scope to its parent (`ownerSlot.setScope(this.scope)`), and each rendering technology chooses who draws it (its own view catalog); the presenter never releases a view either
- `applyParameters()` is called by the navigation system
- The presenter is made with its scope (`super(app, new WishlistScope())`), kept by the base in `scope`, typed and never null: `set` with a different value on a `Prop` marks the view as "dirty" to be sent to the frontend, without `this.changed()`. That is only needed when you change something *inside* an already-assigned value (an item of a list)
- The actions a remote client fires are events the scope declares as final fields (`Event`, `EventOf<T>`, `EventOf2<T, U>`, `EventOf3<T, U, V>`), bound once in the constructor with `bind(...)`. The event guards itself: it runs in a turn of the actions, sends any unhandled failure to `app.alertUnexpectedError()` and, at the end, republishes the address — the body has no generic `try/catch`, it only handles the expected failures. A plain action field no remote client fires (`public Action onX = Action.NOOP;`) is bound with `action(...)`/`actionOf(...)`/`actionOf2(...)`, guarded the same way
- Validation errors go in the scope's `error`, a code and its message together (`this.scope.error.set(1, Messages.errorWishlistItemNotFound())`, `this.scope.error.clear()` when there is none); the message comes from a generated factory, never a text: each key goes in the catalog of **every** language ([`br.com.wdc.store.i18n`](../br.com.wdc.store.i18n/README.md)), and the views translate it

### 1.4 Create the actions (optional)

The presenter reaches the server only through actions ([presentation README → Actions](README.md#actions)). If the wishlist needs data, add its actions to the API contract, in a package of its own, `br.com.wdc.store.api.wishlist`:

```java
package br.com.wdc.store.api.wishlist;

/** The wishlist of the signed-in user. */
public final class WishlistQuery implements ApiAction<WishlistQuery.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    /** What it answers: the entries, and how long the call took. */
    public record Outcome(List<WishlistEntry> entries, ApiTiming timing) {
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /** {@code GET /wishlist}. */
    public static final class Contract extends ActionContract<WishlistQuery, List<WishlistEntry>, Outcome> {

        private Contract() {
            super(HttpMethod.GET, "/wishlist", "wishlist", "The wishlist of the signed-in user",
                    ActionAnswer.listOf(WishlistEntry.CODEC, WishlistEntry.class));
        }

        @Override
        protected void write(ActionRequest request, WishlistQuery action) {
            // it takes nothing
        }

        @Override
        protected WishlistQuery read(ActionRequest request) {
            return new WishlistQuery();
        }

        @Override
        protected Outcome outcome(ApiReply<List<WishlistEntry>> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }
}
```

An action with request values keeps them in private final fields, each `withXxx(...)` answering a copy, and its contract declares each one as a typed parameter (`path("itemId", ParamType.LONG, "The item")`, `query(...)`, `queryList(...)`) or the body (`body(codec, type, doc)`), set in `write` and read back in `read`. List the contract in `StoreApi.ALL`.

The answer is a record of the contract with its hand-written `JsonCodec` (`WishlistEntry.CODEC`); a failure of its own is an item of a `WishlistError` enum, with its text in the catalog (`apiError.wishlist.<name>`). On the server, `WishlistQueryImpl implements ApiImpl<WishlistQuery, List<WishlistEntry>>` in `br.com.wdc.store.api.impl.wishlist` takes the user from `ApiContext` (`context.requireUser()`, never from the request) and reaches `WishlistRepository.BEAN.get()`; register it with its contract (`registry.register(WishlistQuery.CONTRACT, new WishlistQueryImpl())`) in a `WishlistApiImpls.register(...)` of the subject's package, called from `StoreApiImpls.registry(...)`, and run `GenerateOpenApi` to write `docs/openapi.json` again. The steps, one by one: [presentation README → Adding an action](README.md#adding-an-action).

The presenter turns the answer into its structs (`WishlistItem.of(entry)`), in `structs/`.

---

## Step 2 — Register the Navigation Route

### 2.1 Create `WishlistKeys`

Every place has a keys class, in its presenter's package, that **declares the place** and is the only one that knows the names it reads and writes in the intent. It extends the keys of the parent place — under `HomeKeys`, the wishlist requires authentication. The place name goes into the address (`#wishlist?...`) and must be unique in the tree; the prefix (two letters) must be unique in the application.

```java
public final class WishlistKeys extends HomeKeys {

    public static final String PREFIX = "wl";

    public static final CubePlace PLACE = HomeKeys.PLACE.child("wishlist", WishlistPresenter::new);

    private static final class P {
        /** The filtered category. */
        static final String CATEGORY = PREFIX + "-category";
    }

    public WishlistKeys(StoreApplication app) {
        this(app, null);
    }

    public WishlistKeys(StoreApplication app, CubeIntent intent) {
        super(app, intent, PLACE);
    }

    // Getter that never throws (the address comes from outside); setter that removes the name from the address at the default value
    public String category() { ... }
    public WishlistKeys withCategory(String category) { ... }
}
```

### 2.2 Register in `StoreApplication.PLACES`

```java
public static final List<CubePlace> PLACES = List.of(
        RootKeys.PLACE,
        // ...
        WishlistKeys.PLACE);
```

The list loads the keys classes — without it, an F5 on `#wishlist` would fall back to the root, because the place only enters the tree when `WishlistKeys` loads. `PlaceKeysTest` fails if any is left out.

The **hierarchical path** comes from the tree: `new WishlistKeys(app).flip()` instantiates the required presenters (Root → Restricted → Home → Wishlist) and calls `applyParameters` on each one.

---

## Step 3 — Skeleton: expose the presenter to the bridge (backend)

### 3.1 Choose the `CLASS_ID` (classId)

A 12-character hexadecimal identifier, unique among scopes (e.g. `"d1e2f3a4b5c6"`), declared in the scope itself as `public static final String CLASS_ID` (Step 1.2). It is the same one the remote shells use to find the view (`VIEW_ID` in TeaVM, `CID` in the remote SWT shell, `BaseViewClass.FC` in React).

### 3.2 Give each action an event code

The code goes in the event's declaration in the scope (Step 1.2), along with how to read the values from the `formData` the client sends: `public final EventOf<Long> onRemoveItem = eventOf(1, FormParam.asLong("p.itemId"));`. The presenter binds it on the field (`this.scope.onRemoveItem.bind(this::onRemoveItem)`, Step 1.3).

- `FormParam.asLong/asInt/asString(name)` cover the common cases; `FormParam.of(name, conversion)` covers a value with a conversion of its own; `FormParam.ciphered(name)` covers a text the client ciphers with its connection's key (the login password: `eventOf2(1, FormParam.asString("p.userName"), FormParam.ciphered("p.password"))`).
- The code is the contract with the remote clients: the shells send it with the sender generated from the scope (`GenerateViewContract`, ADR 0051): `CartEvents.onRemoveItem(vsid, itemId)` in React, `CartEvents.onRemoveItem(this, itemId)` in Flutter, `CartScopeContract.CartEvents.onRemoveItem(sink, itemId)` in the Java shells, and read the scope through its generated state type (`CartState`, `CartScopeContract.CartState`), each from the file generated for the scope (`generated/contract/presenter/restricted/cart/CartScope.ts`). Run the generator after declaring the event. A code declared twice fails when the scope is made; a code the scope does not declare, an event no presenter bound, or a value that does not decode is the client's mistake (`ClientInputException`). Each event is the value of a final field: `DeclaredEvents` fails on a non-final one (ADR 0045).
- The local views (Vaadin, SWT, teavm.web) do not use the code: they call `scope.onRemoveItem.run(id)` directly.

### 3.3 The skeleton

The presenter does not declare a skeleton: it belongs to the scope. `scope.skeleton(CLASS_ID)` dispatches each event, by its code, to the event the scope declares with it — the remote view is the one that requests it.

If the client also syncs fields before the events, register the `syncScope` in the presenter's constructor with `onSync` (as the login does with the user name; `setSilently` because the client already shows what it sent):

```java
this.scope.onSync(formData -> {
    if (formData.containsKey("userName")) {
        scope.userName.setSilently(CoerceUtils.asString(formData.get("userName")));
    }
});
```

### 3.4 The remote host

Nothing to register: the remote host (`RemoteApplicationSupport.viewOf`) draws any scope with `RemoteViewImpl.forScope`, which reads its `CLASS_ID` via reflection.

`RemoteViewImpl` serializes the scope (the value of each `Prop`; actions are left out; a `Prop<Scope>` is written as `"<field>ViewId"`) and forwards events to the scope's skeleton. When it is written again, the views it no longer refers to are released and the client is told (`releasedViews`).

---

## Step 4 — React Client: Create the Component

### 4.1 Create the view file

Each view lives in the folder of its feature. Create `src/scripts/views/wishlist/WishlistView.tsx` (the components are the Spectrum Web Components re-exported by `@root/swc`):

```tsx
import React from "react"
import { type ViewProps } from "@root/bridge"
import { BaseViewClass } from "@root/utils/ViewUtils"
import { Button, ActionButton } from "@root/swc"
import * as NumberUtils from "@root/utils/NumberUtils"
import { t, tm } from "@root/utils/I18n" // over the generated messages.ts
import { WishlistEmitter, type WishlistState } from "@root/generated/contract/presenter/restricted/wishlist/WishlistScope"

// :: View

class WishlistViewClass extends BaseViewClass<ViewProps, WishlistState> {
  readonly send = new WishlistEmitter(this)

  override render({ className }: ViewProps) {
    const { scope, send } = this

    return (
      <div className={className}>
        <h2>{t("wishlist.title")}</h2>

        {scope.error && <span>{tm(scope.error.message)}</span>}

        {scope.items?.map((item) => (
          <div key={item.id}>
            <span>
              {item.name} — {NumberUtils.formatCurrency(item.price)}
            </span>
            <ActionButton quiet size="s" onClick={() => send.onRemoveItem(item.id)}>
              {t("wishlist.remove")}
            </ActionButton>
          </div>
        ))}

        <Button variant="accent" onClick={() => send.onOpenProducts()}>
          {t("wishlist.back")}
        </Button>
      </div>
    )
  }
}

export default BaseViewClass.FC(WishlistViewClass, WishlistEmitter.CLASS_ID)
```

**Important rules:**
- Run `GenerateViewContract` after declaring the scope (Step 1.2): it writes `WishlistState` (the fields the `ScopeSerializer` writes, typed, with their javadoc; `items` typed by its structure) and `WishlistEmitter`, with the class id and a sender per event.
- The view makes its emitter once, bound to itself (`readonly send = new WishlistEmitter(this)`), and an event goes with its sender, `send.onRemoveItem(itemId)`: it sets the form data of the view's scope under the names the `FormParam`s read (`"p.itemId"`), ciphered where the scope says so, and submits the code. A view never names a code or a form data name.
- The view registers under `WishlistEmitter.CLASS_ID`, never a literal.
- Texts come from the catalog (`t(key)`, `tm(message)`), with each key in every language of [`br.com.wdc.store.i18n`](../br.com.wdc.store.i18n/README.md), and colors from the design tokens of [`br.com.wdc.store.design`](../br.com.wdc.store.design/README.md) (the generated `_tokens.scss`), never literals

### 4.2 Register the view

In the file `src/scripts/index.tsx`, import it and add it to the `bridge.registerComponents(...)` call:

```tsx
import WishlistView from "./views/wishlist/WishlistView"

bridge.registerComponents(
  BrowserView,
  SlotView,
  RootView,
  LoginView,
  RestrictedView,
  CartView,
  CartItemView,
  ReceiptView,
  ProductView,
  ProductsPanel,
  PurchasesPanel,
  WishlistView, // NEW
)
```

---

## Step 5 — Invoke Navigation

You can navigate to the new module from any presenter:

```java
// In HomePresenter: a field in the scope and the binding in the constructor
public final Event onOpenWishlist = event(3);           // HomeScope: a code it does not declare yet
this.scope.onOpenWishlist.bind(this::onOpenWishlist);

private void onOpenWishlist() {
    new WishlistKeys(this.app).flip();
}
```

And in the frontend, add a button or link that emits the corresponding event.

---

## Summary — Checklist

- [ ] **API** (if the module needs data)
  - [ ] The action in `br.com.wdc.store.api.<subject>` (immutable, `ApiAction<Outcome>`, its `CONTRACT` listed in `StoreApi.ALL`), its records with their codecs, and an error item with its catalog text if it has a failure of its own
  - [ ] The implementation in `br.com.wdc.store.api.impl.<subject>`, registered in its subject's `XxxApiImpls` (a new subject: its own, called from `StoreApiImpls.registry(...)`)
  - [ ] `GenerateOpenApi`, to write `docs/openapi.json` again

- [ ] **Presentation**
  - [ ] Create `WishlistScope extends Scope` (`Prop` fields, created with `prop(...)`)
  - [ ] Create `WishlistPresenter extends AbstractCubePresenter<StoreApplication, WishlistScope>`
  - [ ] Create DTOs in `structs/` with `of(...)` from the action's answer
  - [ ] Create `WishlistKeys extends HomeKeys` (unique prefix, `PLACE = HomeKeys.PLACE.child(...)`)
  - [ ] Register `WishlistKeys.PLACE` in `StoreApplication.PLACES`

- [ ] **Skeleton**
  - [ ] Declare a unique `public static final String CLASS_ID` (12 hex chars) in `WishlistScope`
  - [ ] Declare each action a client fires as a final event field with its code (`event(1)`, `eventOf(2, FormParam...)`) and bind it in the presenter (`scope.onX.bind(...)`)
  - [ ] `scope.onSync(...)` in the constructor, if the client syncs fields
  - [ ] In each local host, add the view to the host's view catalog (in `StoreVaadinApplication.VIEWS`: `WishlistScope.class, (app, s) -> new WishlistViewVaadin(app, (WishlistScope) s)`); the remote host registers nothing

- [ ] **React Client**
  - [ ] Create `views/wishlist/WishlistView.tsx` with `BaseViewClass.FC(Class, CLASS_ID)`
  - [ ] Define event codes (must match the codes the scope declares)
  - [ ] Define the scope type (must match the Java scope's fields; `error?: ScopeError`)
  - [ ] Add the view's texts (`wishlist.*`, the `error.wishlist.*` of the presenter) to the catalog of every language and run `GenerateMessages`; colors from the design tokens
  - [ ] Register in `index.tsx` via `bridge.registerComponents()`

---

## Variant: Segment (Panel)

If the new module is a **panel embedded** in another view (like the products panel inside Home), it **does not get a presenter** or a file: it is a smaller scope, a public static inner class of the scope of whoever shows it. The owning presenter binds its events and puts it in the scope; the host chooses the view:

```java
public class HomeScope extends Scope {

    public static class WishlistPanelScope extends Scope {
        public static final String CLASS_ID = "e1f2a3b4c5d6";   // the segment's remote view

        public final Prop<List<WishlistItem>> items = prop(List.of());
        public final EventOf<Long> onRemoveItem = eventOf(1, FormParam.asLong("p.itemId"));
    }

    public final Prop<WishlistPanelScope> wishlistPanel = prop();
}

// In HomePresenter: in the constructor, the segment's events (dispatched by the segment's skeleton)
wishlistPanel.onRemoveItem.bind(this::onRemoveItem);

// On initialization: just put it in the Home scope
this.scope.wishlistPanel.set(this.wishlistPanel);

// In each local host: the host's own view catalog (here, StoreVaadinApplication.VIEWS)
HomeScope.WishlistPanelScope.class,
        (app, s) -> new WishlistPanelViewVaadin(app, (HomeScope.WishlistPanelScope) s)
```

The segment:
- Has **no** presenter, keys class, or place
- Its view is created when the parent's view requests it while drawing (`this.viewOf(scope.wishlistPanel.get())`); a change in the segment redraws only that view (until then, nothing draws it, and the parent's drawing draws it as it is). The presenter never releases it: when the parent's view draws without it (the segment left the `Prop`, or the parent itself was let go), the rendering technology releases it
- On the remote host `RemoteViewImpl.forScope` reads the `CLASS_ID`: nothing to register; the parent references it as `"wishlistPanelViewId"`
