# WDC Store — Presentation

Presentation layer of the WDC Store system, implemented with the **Cube MVP** pattern. It contains the presenters, scopes, the API session, DTOs and the navigation system; it reaches the server only through the actions of `br.com.wdc.store.api`. This layer is view-technology agnostic — it does not depend on React, Javalin or any UI framework.

## Dependencies

| Artifact | Role |
|----------|-------|
| `br.com.wdc.store.api` | The actions (and, through it, `framework-api`, with `Scram`, the client side of the sign-in) |
| `br.com.wdc.store.i18n` | The UI texts (`Messages`) |
| `framework-cube` | Cube MVP engine (presenters, scopes, navigation) |
| `framework-cube-session` | `SessionApplication`: the signed-in user, the `UserSession`, the session's cycle and its hooks |
| `jsr305` | `@Nullable` annotations (scope provided) |

No server code reaches this module: the build fails if its classpath holds the entities, the repositories, the actions' implementations or the server's framework ([ADR 0046](../../../docs/adr/0046-the-client-side-holds-no-server-code.md)).

Logging uses the framework's `Log` facade (`framework-commons`).

## Package Structure

```mermaid
graph TD
    root["br.com.wdc.store.presentation"]
    root --> StoreApp["StoreApplication.java"]
    root --> StorageKeys["StorageKeys.java"]
    root --> ApiErrorMessages["ApiErrorMessages.java"]

    root --> exception["exception/"]
    exception --> ProductNotFound["ProductNotFoundException.java"]
    exception --> PurchaseNotFound["PurchaseNotFoundException.java"]

    root --> presenter["presenter/"]
    presenter --> RootK["RootKeys.java"]
    presenter --> RootP["RootPresenter.java"]
    presenter --> RootS["RootScope.java"]

    presenter --> open["open/"]
    open --> OpenP["OpenPresenter.java, OpenKeys.java"]
    open --> login["login/"]
    login --> LoginP["LoginPresenter.java, LoginKeys.java"]
    login --> LoginS["LoginScope.java"]
    login --> LoginStructs["structs/Subject.java"]

    presenter --> restricted["restricted/"]
    restricted --> RestrictedP["RestrictedPresenter.java, RestrictedKeys.java"]
    restricted --> home["home/"]
    home --> HomeP["HomePresenter.java, HomeKeys.java"]
    home --> HomeS["HomeScope.java (with ProductsPanelScope and PurchasesPanelScope)"]
    home --> HomeStructs["structs/PurchaseInfo.java"]

    restricted --> products["products/"]
    products --> ProductP["ProductPresenter.java, ProductKeys.java"]
    products --> ProductS["ProductScope.java"]
    products --> ProductStructs["structs/ProductInfo.java"]

    restricted --> cart["cart/"]
    cart --> CartP["CartPresenter.java, CartKeys.java"]
    cart --> CartS["CartScope.java (with CartItemScope)"]
    cart --> CartMgr["CartManager.java"]
    cart --> CartStructs["structs/CartItem.java"]

    restricted --> receipt["receipt/"]
    receipt --> ReceiptP["ReceiptPresenter.java, ReceiptKeys.java"]
    receipt --> ReceiptS["ReceiptScope.java"]
    receipt --> ReceiptStructs["structs/ReceiptForm.java, ReceiptItem.java"]
```

## Navigation Hierarchy

The system has 8 places organized in 4 levels:

```mermaid
graph TD
    ROOT["ROOT (public)"]
    ROOT --> OPEN["OPEN (open)<br/><small>guard: if authenticated → RESTRICTED</small>"]
    ROOT --> RESTRICTED["RESTRICTED (restricted)<br/><small>guard: if not authenticated → OPEN</small>"]
    OPEN --> LOGIN["LOGIN (login)<br/><small>public area</small>"]
    RESTRICTED --> HOME["HOME (home)<br/><small>restricted area (requires Subject)<br/>?hm-page=N (from 2)</small>"]
    HOME --> PRODUCT["PRODUCT (product)<br/><small>?pr-id=N</small>"]
    HOME --> CART["CART (cart)"]
    HOME --> RECEIPT["RECEIPT (receipt)<br/><small>?rc-id=N</small>"]
```

Each place has a keys class (`XxxKeys`, in its presenter's package) that **declares the place** from the place of the keys it extends — `RootKeys → RestrictedKeys → HomeKeys → ProductKeys` — and is the only one that knows the names the place reads and writes in the intent, all with its two-letter prefix (`pr-id`, `rc-id`, `hm-page`; an attribute such as `lg-session-expired` never goes in the address). Ids start at 1: the keys take only an id above 0. The getters validate and never throw (the address comes from outside); the setter removes the name from the address when it receives the default. `StoreApplication.PLACES` lists all places, which loads the classes before an address is resolved by name. The full convention is in the Javadoc of `RootKeys`; `PlaceKeysTest` checks prefixes and the tree.

```java
// Navigate to a product's detail, from the current state
new ProductKeys(app)
        .withProductId(productId)
        .flip();

// Inside applyParameters: read, and redirect with the in-transit intent
var keys = new ProductKeys(this.app, intent);
if (keys.productId() == null) {
    new HomeKeys(this.app, intent).flip();
    return false;
}
```

The `OpenPresenter` and `RestrictedPresenter` presenters act as **navigation guards**: they redirect automatically based on the presence/absence of the `Subject`.

## Presenter Hierarchy

```mermaid
graph TD
    RootP["RootPresenter<br/><small>contentSlot → child scope<br/>Scope: RootScope</small>"]

    RootP --> OpenP["OpenPresenter<br/><small>Guard: redirects if authenticated</small>"]
    RootP --> RestrictedP["RestrictedPresenter<br/><small>Guard: redirects if not authenticated</small>"]

    OpenP --> LoginP["LoginPresenter<br/><small>Authentication<br/>Scope: LoginScope<br/>UserSession.signIn</small>"]

    RestrictedP --> HomeP["HomePresenter<br/><small>contentSlot + panels (segments) + CartManager<br/>Scope: HomeScope ⊃ ProductsPanelScope, PurchasesPanelScope</small>"]

    HomeP --> ProductP["ProductPresenter<br/><small>Detail + add to cart<br/>Scope: ProductScope</small>"]
    HomeP --> CartP["CartPresenter<br/><small>Editing + purchase checkout<br/>Scope: CartScope</small>"]
    HomeP --> ReceiptP["ReceiptPresenter<br/><small>Receipt<br/>Scope: ReceiptScope</small>"]
```

### Presenters and segments

| What | How | Use |
|------|------|-----|
| **Presenter** | `AbstractCubePresenter<StoreApplication, XxxScope>`, made with its scope, managed by navigation via `applyParameters` | Places with their keys class (`XxxKeys`) |
| **Segment** | inner scope (`HomeScope.ProductsPanelScope`), actions bound by the presenter, view from each rendering technology's catalog, requested by the parent's view while it draws | Panels embedded in Home: no presenter of their own |

## Module Components

### StoreApplication

Abstract class that extends `SessionApplication` (`framework-cube-session`). Holds the global state:

- `subject` — authenticated user (`Subject`)
- `session` — the API session every action goes with (`UserSession`)
- `cart` — shopping cart (`CartManager`)
- `flip(String)` (from `CubeApplication`), or `new XxxKeys(app)...flip()` — programmatic navigation
- `PLACES` — the list of all places
- `alertUnexpectedError(...)` — sets `RootScope.errorMessage` and counts `RootScope.errorSeq` (the toast)

### The server and authorization

The presenters never reach the repositories: each thing they ask of the server is an action ([below](#actions)), run with the application's `UserSession`. Authorization (RBAC) lives in each action's implementation, on the server, the same whether the presenter runs in the server's process (Vaadin, SWT, remote host) or in the browser (teavm.web): a purchase is the session user's, a receipt is found only for its buyer. Details: [security-architecture.md](../../../docs/security-architecture.md#authorization-per-action).

### Scope

Each presenter has its `Scope` in **its own file**, next to it (`XxxScope.java`). A scope that only exists inside it — a Home panel, the cart row — is a public static inner class of it (`HomeScope.ProductsPanelScope`, `CartScope.CartItemScope`). Each observed field is a `Prop`, created with `prop(...)`; the presenter is made with it (`super(app, new XxxScope())`), which binds it to the application, and then `set` with a different value (`equals`) requests the redraw on its own — the presenter does not call `scope.changed()` afterwards. The view reads with `get()`. The scope declares its `CLASS_ID` (the bridge protocol classId); the presenter neither creates nor releases a view — each rendering technology draws the scope with the view its own catalog registers for the class, and lets go of it when the scope leaves the screen. Remote serialization is automatic (`ScopeSerializer`, via reflection over the public fields, writing the value of each `Prop`; a `Prop<Scope>`, like the `content` of Root and Home, is written as `"<field>ViewId"`):

```java
public class ProductScope extends Scope {
    public static final String CLASS_ID = "48b693f67410";

    public final Prop<ProductInfo> product = prop("product");
    public final ErrorProp<Message> error = errorProp("error");
}

// ProductPresenter is made with it
public class ProductPresenter extends AbstractCubePresenter<StoreApplication, ProductScope> {
    public ProductPresenter(StoreApplication app) {
        super(app, new ProductScope());
        ...
    }
}
```

**Changing something inside an already-assigned value** (an item of a list) does not go through the prop: in that case, either assign a new value or call the prop's `touch()`, which draws that prop again (remotely, that field alone). The structures the scopes carry are equal by value (`equals`/`hashCode`), so a list loaded again with the same data is no change. A notice that may repeat with the same text carries a counter instead: `StoreApplication.alertUnexpectedError` increments `RootScope.errorSeq`, and the view shows the unexpected error as a toast whenever the count changes. Both are kept props: a navigation that fails after the toast leaves it shown. A session that ends without the user asking is no toast: the login says it, as its own error. A list whose items change gets one row scope per item instead (`CartScope.CartItemScope`, reconciled by `CartPresenter.syncRows`), so only the changed row redraws.

The JSON generated by the serializer uses `"#"` as the key for the `instanceId`:

```json
{ "#": "view-instance-id", "product": {...}, "error": null }
```

A `Message` (`br.com.wdc.store.i18n`) is written as an object with its key and arguments, which the client translates in the user's language; the scope's error goes as its code and its message:

```json
{ "#": "view-instance-id", "product": {...}, "error": { "code": 3, "message": { "key": "error.home.productNotFound", "args": {} } } }
```

An argument is a string — a number, a date and a date-time as a plain decimal, an ISO date and an ISO instant, which the client formats in the user's language — or a message of its own, written the same way: `{ "key": "error.unexpectedWithCause", "args": { "cause": { "key": "...", "args": {...} } } }` ([ADR 0042](../../../docs/adr/0042-message-arguments-are-typed.md)).

### Actions

Whatever a presenter asks of the server is an **action** of the API contract, `br.com.wdc.store.api` (a package per subject: `product`, `purchase`, `session`; [ADR 0041](../../../docs/adr/0041-presenters-reach-the-server-through-actions.md)). An action is an immutable value: each `withXxx(...)` answers a copy with that field set. The application's runner (`this.app.actions()`) carries it out and answers the action's `Outcome`: the body, the timing of the call and what the case reads from the answer's headers ([ADR 0049](../../../docs/adr/0049-an-action-answers-its-outcome.md), [ADR 0060](../../../docs/adr/0060-an-action-declares-its-contract-and-the-application-runs-it.md)):

```java
var product = this.app.actions().run(new ProductQuery()
        .withProductId(id))
        .product();
```

The presenter does not know where the action runs. Where the presenters run on the server (Vaadin, SWT, the remote host), the host made the application with `StoreApiImpls::actions`, a `LocalActionRunner`, and the call never leaves the process; in teavm.web the runner is an `HttpActionRunner`, and each action is one REST call, written from the action's contract. Either way the server runs the same implementation, which decides who may take it, and a write runs in one transaction of its own: the presenter opens none.

The name says the subject and the verb; the HTTP method of its route says what it guarantees:

| Method | Safe | Idempotent | Transaction | Store actions |
|--------|------|------------|-------------|---------------|
| `GET` | yes | yes | none of its own | `ProductQuery`, `ProductListQuery`, `ProductPricesQuery`, `PurchasesPageQuery`, `ReceiptQuery`, `SessionQuery` |
| `POST` | no | no — but the same call sent again (same `X-Request-Id`) is carried out once | one, opened by the server | `PurchaseCreate`; the sign-in actions (`SignInChallenge`, `SignIn`, `SessionResume`, `SessionRenew`, `SignOut`), which keep their own |
| `PUT` | no | yes: the same call sent again leaves the same state | one, opened by the server | `ProductPriceUpdate`, `ProductImageUpdate` |

`PATCH` and `DELETE` are there for the actions that need them, with the guarantees of the verb. The answers are records of the contract (`ProductItem`, `PurchasePage`, `Receipt`...); the presenter turns them into its structs (`ProductInfo.of(item)`).

| Action | Request | Response |
|--------|---------|----------|
| `ProductQuery` | `withProductId` | `ProductItem` (`product.NOT_FOUND` when there is none) |
| `ProductListQuery` | `withLimit` | `List<ProductItem>` (without description) |
| `ProductPricesQuery` | `withProductId` (a list) | `List<ProductPrice>` (the current price of each product; a product gone is absent) |
| `PurchasesPageQuery` | `withPage`, `withPageSize` | `PurchasePage` of the signed-in user (most recent first) |
| `ReceiptQuery` | `withPurchaseId` | `Receipt` (`purchase.NOT_FOUND` for another user's purchase) |
| `PurchaseCreate` | `withLines` (product id and quantity) | `Long` (purchase id), bought by the session's user at the products' current prices |
| `ProductPriceUpdate` | `withProductId`, `withPrice` | `ProductItem` with its new price; only for its `ROLES`, ADMIN or MANAGER (`api.FORBIDDEN` to anyone else, `product.INVALID_PRICE`, `product.NOT_FOUND`) |
| `ProductImageUpdate` | `withProductId`, `withImage` (the bytes) | nothing; only for its `ROLES`, ADMIN or MANAGER; a PNG or a JPEG by its bytes, at most 2 MB (`product.INVALID_IMAGE`, `product.NOT_FOUND`) |
| `SessionQuery` | — | `SessionUser`, with the user's roles (`api.SESSION_EXPIRED` when the session ended) |

**Files** ([ADR 0103](../../../docs/adr/0103-files-go-over-the-remote-channel.md)). The product screen lets an administrator or a manager replace the image (`ProductScope.imageEditable`, the event `onChangeImage`, `FormParam.file("p.image")`): the presenter refuses by what the client says first (a PNG or a JPEG, at most 2 MB), reads the file off the turn (`app.clientFile(file, ProductImageUpdate.MAX_IMAGE)` in a `Delivery`) and sends it with `ProductImageUpdate`, which judges the bytes again. The receipt offers itself as a text file in the user's language (`ReceiptFile`, `ReceiptScope.download`, a `downloadProp()` the event `onDownload` fills): every shell saves it once.

The sign-in actions are not called by the presenters one by one: **`UserSession`** (`app.getSession()`) is the application's API session. `signIn(userName, password)` runs the SCRAM-SHA-256 exchange (`SignInChallenge`, then `SignIn`, checking the server's signature); `resume(persistentToken)` signs in again with the "remember me" token; `signOut()` ends the session. It runs them through the application's runner, renews the access token once when the server refuses it as expired (and the call is made again), and gives the roles a renewal answers to the application's subject.

**Failures.** An action fails with an `ApiException` that carries an item of an error enum: the subject's (`ProductStructs.Error`, `PurchaseStructs.Error`, `SessionStructs.Error`) or `Api.Error` (`SESSION_EXPIRED`, `FORBIDDEN`, `INVALID_INPUT`, `NOT_FOUND`, `TOO_MANY_REQUESTS`, `UNAVAILABLE`, `INTERNAL`...). The presenter handles the ones its screen has a message for, by `caught.is(item)`, and lets the others go: the action guard shows them as an unexpected error, by the text the catalog has for their code (`ApiErrorMessages`: `purchase.INVALID_ITEM` is `apiError.purchase.invalidItem`).

```java
try {
    purchaseId = this.cart.commit(this.app.actions());
} catch (ApiException caught) {
    if (caught.is(PurchaseStructs.Error.PRODUCT_NOT_FOUND)) {
        this.alertProductNotFound();
        return;
    }
    throw caught;
}
```

#### Adding an action

1. **The action**, in `br.com.wdc.store.api.<subject>`: a `final` class implementing `ApiAction<Outcome>`, with private final request fields, `withXxx(...)` answering a copy (a private constructor with every field) and `xxx()` readers; its `Outcome`, a record nested in it with the body first and the `ApiTiming` (`ProductQuery.Outcome(ProductItem product, ApiTiming timing)`; only the timing for an answer without a body); and its static `CONTRACT`, a nested `Contract extends ActionContract<Xxx, Body, Outcome>` — the method, the route, the subject, the summary, the answer (`ActionAnswer.of(codec, type)`, `optional`, `listOf`, `bytes`, `none`), the subject's error items it may answer, `markPublic()` only for what an anonymous user may take, each parameter as a typed field (`path(...)`, `query(...)`, `queryList(...)` with its `ParamType` and doc) and the body (`body(codec, type, doc)`), and `write`, `read` and `outcome` (`return new Outcome(reply.body(), reply.timing());`). List the contract in `StoreApi.ALL`. A field the request needs is required by the contract (a path parameter) or its codec (`Codecs.required`), which refuse it with `api.INVALID_INPUT`; the implementation does not check it again.
2. **Its records**, in the same package, each `@JsonRecord`, handing out `public static final JsonCodec<X> CODEC = <Enclosing><Name>Codec.INSTANCE`, which the annotation processor writes from the components (`@JsonField` for what is not the default; ADR 0134) — the contract compiles to TeaVM, so no reflection.
3. **An error item**, if the action has a failure of its own: a new item in the subject's enum (`PurchaseStructs.Error`), with its HTTP status and message, and its text in the catalog of every language (`apiError.<subject>.<name>`, then `StoreCodegen messages`; `ApiErrorTextsTest` fails without it).
4. **The implementation**, `XxxImpl implements ApiCall<Xxx, Body>` in `br.com.wdc.store.api.impl.<subject>`, made for each call from its `ApiContext` (the context and the repositories in final fields): it takes the user from the context (`context.requireUser()`), never from the request, scopes every id it receives to that user, reaches the repositories through their `BEAN`, and throws `ApiException(item)` for an expected failure. Register it with its contract in its subject's `XxxApiImpls.register(...)` (`registry.register(Xxx.CONTRACT, XxxImpl::new)`; a new subject gets its own, called from `StoreApiImpls.registry(...)`): the start (`requireExactly(StoreApi.ALL)`) refuses an action without an implementation, an implementation without an action, and two actions with the same method and route.
5. **The contract**: run `StoreCodegen openapi` (`store.scripts`) to write `docs/openapi.json` again; `OpenApiSpecTest` fails while the committed document differs from the contracts.
6. **A test** of the action (`StoreActionTest`), in the process and over REST.

### DTOs (structs)

`Serializable` objects used to transfer data between layers:

- **Public fields** (no getters/setters) — except `Subject`, which keeps its fields private behind getters
- **`of(...)`** (static) — factory that converts from the action's answer (`ProductInfo.of(ProductItem)`, `Subject.of(SessionUser)`, `ReceiptForm.of(Receipt)`); `CartItem.create(ProductInfo, quantity)` builds a cart row

| DTO | Package | Main fields |
|-----|--------|------------------|
| `Subject` | `open/login/structs/` | id, nickName |
| `ProductInfo` | `restricted/products/structs/` | id, image, name, description, price |
| `CartItem` | `restricted/cart/structs/` | id, image, name, price, quantity |
| `PurchaseInfo` | `restricted/home/structs/` | id, date (the day, in the client's time zone), total, items (names) |
| `ReceiptForm` | `restricted/receipt/structs/` | date (the day, in the client's time zone), total, items |
| `ReceiptItem` | `restricted/receipt/structs/` | id, description, value, quantity |

### Constants

- **`XxxKeys`** (one per place, in `presenter/**`) — the names each place reads and writes in the intent, typed
- **`StorageKeys`** — the client storage keys: the authentication tokens and the cart (`CART`, in the session scope — it survives a page reload, not the end of the session)

### CartManager

In-memory cart manager with an event system, kept across page reloads through a snapshot in the client's session storage (`HomePresenter` writes it on each change, restores it when Home starts for the same user, and removes it on sign-out):

- `addProduct(ProductInfo, quantity)` — adds or increments an item; answers what it holds (`Kept`), at most `MAX_QUANTITY` (9,999), with `limited` when more was asked
- `modifyProductQuantity(productId, quantity)` — changes the quantity, within the same bound; `null` when the product is not in the cart
- `reprice(prices)` — takes the current prices and drops the products gone, before a purchase ([ADR 0038](../../../docs/adr/0038-the-cart-buys-at-the-total-it-shows.md))
- `removeProduct(productId)` — removes an item
- `commit(ActionRunner)` — buys what the cart holds through `PurchaseCreate` (one action, one transaction on the server) and returns the purchase id
- `addCommitListener(ThrowingRunnable)` / `addChangeListener(ThrowingRunnable)` — listeners to reload panels
- `snapshot(userId)` / `Snapshot.parse(text)` — the kept form of the cart (`userId|productId:quantity,...`; names and prices are read again from the products on restore)

## Conventions

### Package organization by feature

Each feature follows the structure:
```mermaid
graph TD
    feature["presenter/restricted/&lt;feature&gt;/"]
    feature --> Presenter["&lt;Feature&gt;Presenter.java"]
    feature --> Scope["&lt;Feature&gt;Scope.java"]
    feature --> structs["structs/ (optional)"]
    structs --> DTO["&lt;FeatureDTO&gt;.java"]
```

### Presenter pattern

```java
public class XxxPresenter extends AbstractCubePresenter<StoreApplication, XxxScope> {

    // 1. Logger
    private static final Log LOG = Log.getLogger(XxxPresenter.class);

    // 2. Internal fields — the scope is the base's `scope`, typed XxxScope (it lives in XxxScope.java, alongside;
    //    observed fields are Props; serialization via reflection)

    // 3. Constructor: made with its scope, then binds each event the scope declares (scope.onXxx.bind(this::onXxx))
    public XxxPresenter(StoreApplication app) { super(app, new XxxScope()); }

    // 4. Events (onXxx, each named like its event)
    // 5. Cube API (applyParameters — ends with keys.showInParent(this.scope) —, publishParameters)
    // 6. Messages (alertXxx, errorXxx)
}
```

### Loads off the turn of the actions

A load the screen need not wait for is a `Delivery` (ADR 0044): the presenter makes it once, in a field, with what to do with the answer and with a failure, and starts it as often as the screen needs. The Home loads its products and its purchases so:

```java
private final Delivery<PurchasePage> purchasesLoad = delivery(this::showPurchases,
        caught -> loadFailed("purchases", caught))
        .complementary();

private void loadPurchases() {
    var call = new PurchasesPageQuery()
            .withPage(panel.page.get())
            .withPageSize(panel.pageSize.get());
    var actions = this.app.actions();
    this.purchasesLoad.start(() -> actions.run(call)
            .page());
}
```

`.complementary()` says the history only completes the Home (ADR 0053): the Home is drawn without waiting for it, and a remote client is not held for it. The products are not complementary: the Home waits for them.

The call runs off the turn: the Home keeps answering clicks and Back while it runs. Its answer comes in a turn of its own, guarded as an action is; only the last start's answer is shown (the page asked last), none once the presenter is released, and a start inside a navigation waits for the navigation to be accepted. The call reads nothing of the scope: what it needs is read before `start`, in the turn.

A long call tells how far it got (ADR 0104): a delivery made with `.reporting(...)` hands its call a `Progress`, whose reports reach the presenter as the answer does, guarded the same way. The product screen tells the step the image being sent is at:

```java
private final Delivery.Reporting<ProductImageUpdate, Message> imageUpload = delivery(this::imageReplaced,
        this::imageRefused)
        .reporting(this::imageProgressed);

this.imageUpload.start(progress -> {
    progress.report(Messages.productImageReading());
    var image = read.get();
    if (!progress.wanted()) {
        return null;
    }
    var update = new ProductImageUpdate()
            .withProductId(productId)
            .withImage(image);
    actions.run(update, progress.from(ProductPresenter::messageOf));
    return update;
});
```

The action reports the steps of the server too (ADR 0116): `ProductImageUpdate` is an `ApiAction.Reporting` whose implementation reports `CHECKING`, then `SAVING`. Run with the delivery's `progress`, its reports reach the presenter as its own, and `progress.from(...)` turns each step into the text the screen shows. `imageProgressed` puts the step in `ProductScope.imageProgress`, which every shell shows in place of the "Replace image" button; the answer, or the refusal, takes it away.

### Asking the user: the dialogs

To ask before doing what cannot be taken back, or tell the user something they close, a presenter goes through the application's dialogs (ADR 0055), drawn over the screen from `RootScope.dialog`:

```java
this.app.getDialogs()
        .confirm(this, Messages.cartRemoveQuestion(name), this::removeAnswered);

this.app.getDialogs()
        .alert(this, AlertSeverity.SUCCESS, Messages.productPriceChanged(name, price));
```

Asking does not wait: the answer comes later, in a turn of its own, to the presenter that asked, and reads the screen as it is then (the cart removes an item that is still there; the price changes only for the product still shown). A navigation accepted takes away the dialogs asked before it. The Store asks before removing a cart item, signing out and changing a price, says the new price is recorded, and warns when a purchase was refused because the prices changed.

### Error pattern

Presenters do not throw exceptions to the view. Instead, they set the Scope's `error` (an `ErrorProp`: a code and a message together, `clear()` when there is none) — and `set` already requests the redraw. The message is a `Message` (a catalog key and its arguments), made by the generated factories of `Messages` ([`br.com.wdc.store.i18n`](../br.com.wdc.store.i18n/README.md)), typed by the placeholders (`Messages.errorCartQuantityAboveMaximum(CartManager.MAX_QUANTITY)` takes a `Number`); the presenter carries no text, and each view shows it in the user's language, numbers and dates formatted:

```java
private void alertProductNotFound() {
    this.scope.error.set(3, Messages.errorHomeProductNotFound());
}
```

Unexpected errors do not need `try/catch`: actions are guarded. Each action a client fires is an event the Scope declares as a final field, bound once in the presenter's constructor; the event guards itself — it runs in a turn of the actions, sends the unhandled failure to the presenter's `onActionFailure`, which by default calls `app.alertUnexpectedError` (`StoreApplication`), and, at the end, republishes the address:

```java
// CartScope.java
public class CartScope extends Scope {
    // ...
    public final Event onBuy = event(1);
    public final Event onOpenProducts = event(3);
}

public CartPresenter(StoreApplication app) {
    super(app, new CartScope());
    this.cart = app.getCart();
    this.scope.onBuy.bind(this::onBuy);   // onBuy() handles only the ApiException items it has a message for
    this.scope.onOpenProducts.bind(this::onOpenProducts);
}

// a row (segment) gets its own events, reading the formData; CartItemScope declares
// public final EventOf<Integer> onModifyQuantity = eventOf(2, FormParam.asInt("p.quantity"));
// each row's events act on its product: a small object holds it, and its methods are bound
var events = new RowEvents(productId);
row.onRemove.bind(events::onRemove);
row.onModifyQuantity.bind(events::onModifyQuantity);
```

The view triggers the action through the scope it draws (`scope.onBuy.run()`), and a remote client's event goes to the scope (`scope.dispatch(code, formData)`), which runs the event it declares with that code; what the user types in a form is a field of the scope (`field(...)` with the next event, `liveField(code, ...)` at once; `FieldProp`, ADR 0126), which `scope.sync(formData)` applies before the events of a message. The scope declares each code and its form data names in the event itself (`eventOf(2, FormParam.asInt("p.quantity"))`; a password the client ciphers is `FormParam.ciphered("p.password")`); a code the scope does not declare, an event no presenter bound, or a value that does not decode is the client's mistake. The remote clients' contract is generated from these declarations (`GenerateViewContract`: one file per top-level scope and per structure, with a typed sender per event and the scope's state typed, checked by `ViewContractTest`; ADRs 0043, 0045, 0051).
