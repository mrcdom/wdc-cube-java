# Your first screen, end to end

This tutorial builds one screen of a Cube MVP application, piece by piece, in the order you write them. It follows a real
screen of the sample application (the WDC Store): the product page, which shows one product and lets the user add it to
the cart. Every snippet is the Store's code, trimmed to what the step teaches (`// ...` marks a cut).

When you finish, you will know which pieces a screen is made of, which one to write first, and why each one exists.

## 0. The picture

This section gives you the map: what the pieces are and how a click travels through them.

A screen is a **scope** (the state it shows) owned by a **presenter** (the logic). The presenter reaches the server only
through **actions**. A **view** draws the scope and turns the user's gestures into the scope's **events**. The presenter
knows nothing about views, so the same presenter serves every rendering technology.

```mermaid
flowchart LR
    subgraph Client["Client (browser, desktop)"]
        V["View<br/>ProductView"]
    end
    subgraph Presentation["Presentation (runs on the server or locally)"]
        S["Scope<br/>ProductScope"]
        P["Presenter<br/>ProductPresenter"]
        K["Keys<br/>ProductKeys"]
    end
    subgraph Server["Server"]
        A["Action<br/>ProductQuery"]
        I["Implementation<br/>ProductQueryImpl"]
        R[("Repository")]
    end
    V -- "1. event (code + form data)" --> S
    S -- "2. bound method" --> P
    K -- "address parameters" --> P
    P -- "3. actions().run(...)" --> A
    A -- "4. contract (in process or REST)" --> I
    I --> R
    I -- "5. Outcome" --> P
    P -- "6. prop.set(...)" --> S
    S -- "7. patch of the props changed" --> V
```

1. The user clicks "Add to Cart". The view sends the event `onAddToCart` with its form data.
2. The scope runs the presenter method bound to that event, in a turn of the application's actions.
3. To read or write data, the presenter runs an action through `app.actions()`.
4. The action's contract carries it to its implementation: a method call in the same process, or a REST call.
5. The implementation answers a body; the presenter receives the action's `Outcome`.
6. The presenter sets props of the scope.
7. Each prop that changed asks for a redraw; a remote view receives only the props that changed.

## 1. The modules you depend on

This section tells you which framework artifacts go where, so client code never sees server code.

All artifacts have the group `io.github.mrcdom.wdc.java`. An application is split into modules the same way the Store is.

| Your module | Holds | Depends on |
|-------------|-------|------------|
| `xxx.api` | The actions: requests, answers, errors | `framework-api` |
| `xxx.i18n` | The text catalog and its generated classes | — |
| `xxx.presentation` | Keys, scopes, presenters | `framework-cube`, `framework-cube-session`, your `api` and `i18n` |
| `xxx.domain` | Entities, criteria, repositories | `framework-domain` |
| `xxx.api.impl` | The actions' implementations | `framework-api-server`, `framework-auth`, your `api` and `domain` |
| `xxx.tests` | Tests | `framework-cube-test` (scope `test`) |

The `api` and `presentation` modules are the **client side**: they may run in a browser (compiled by TeaVM) or in a
desktop process. The Store enforces this with a Maven Enforcer rule, `no-server-code`, in `br.com.wdc.store/pom.xml`. A
module sets `store.serverCodeAllowed` to `false` and the build then refuses, on its classpath, the domain, the
implementations, the persistence and the server's framework modules (`framework-domain`, `framework-persistence`,
`framework-jooq`, `framework-api-server`, `framework-auth`, ...).

**What you write:** the same split, and the same rule in your parent pom.

**Rule to remember:** a presenter reaches the server only through actions, never through a repository (ADR 0041, 0046).

## 2. The place and its keys

This section gives your screen an address: a name in the navigation tree and the parameters it reads from the URL.

A **place** is a destination. Its **keys** class declares the place and is the only class that knows the names of its
parameters. Each keys class has a two-letter prefix, unique in the application, and every name it declares starts with
it.

```java
public final class ProductKeys extends HomeKeys {

    public static final String PREFIX = "pr";

    public static final CubePlace PLACE = HomeKeys.PLACE.child("product", ProductPresenter::new);

    private static final class P {
        /** The product shown. */
        static final String PRODUCT_ID = PREFIX + "-id";
    }

    public ProductKeys(StoreApplication app, CubeIntent intent) {
        super(app, intent, PLACE);
    }
    // ...

    /** A positive id (ids start at 1), or {@code null} when the address carries none it can use. */
    public Long productId() {
        var id = intent().getParameterAsLong(P.PRODUCT_ID, null);
        return id != null && id > 0 ? id : null;
    }

    public ProductKeys withProductId(Long id) {
        intent().setParameter(P.PRODUCT_ID, id != null && id > 0 ? id : null);
        return this;
    }
}
```

Points to notice:

1. `PLACE` is a child of the home's place, and `ProductKeys` extends `HomeKeys`. The class tree is the place tree.
2. `child("product", ProductPresenter::new)` names the place and says how to make its presenter.
3. The getter validates: the address is input from outside, so it returns a usable value or `null` and never throws.
4. The setter given `null` removes the parameter from the address.

Every place goes in the list the application is made with:

```java
    public static final List<CubePlace> PLACES = List.of(
            RootKeys.PLACE,
            // ...
            ProductKeys.PLACE,
            ReceiptKeys.PLACE);
```

`CubeApplication` refuses a name used twice, a missing root, or two roots. To navigate, build the keys and flip:

```java
new ProductKeys(this.app)
        .withProductId(id)
        .flip();
```

**What you write:** one `XxxKeys` per place, extending the keys of its parent place, listed in your application's `PLACES`.

**Rule to remember:** parameter names live only in the keys; everyone else calls `withXxx(...)` and `xxx()`.

## 3. The scope

This section defines what the screen shows and what the user can do on it, as plain fields.

A **scope** is the screen's state. Each observed field is a `Prop`; each thing a client can trigger is an event with a
numeric code and the form data it reads.

```java
public class ProductScope extends Scope {

    public static final String CLASS_ID = "48b693f67410";

    public final Prop<ProductInfo> product = prop("product");
    public final ErrorProp<Message> error = errorProp("error");

    /** Whether the signed-in user may change the price: the screen offers it; the server checks it again. */
    public final Prop<Boolean> priceEditable = prop("priceEditable", false);
    // ...

    public final EventOf<Integer> onAddToCart = eventOf(2, FormParam.asInt("p.quantity"));
    public final EventOf<String> onChangePrice = eventOf(3, FormParam.asString("p.price"));
    public final Event onOpenProducts = event(1);
    // ...
}
```

| Member | What it is |
|--------|-----------|
| `CLASS_ID` | The id under which every client registers the view of this scope. Unique in the application; the generator refuses a duplicate. |
| `Prop<T>` | A value the view draws. `set` with a different value (by `equals`) requests the redraw. |
| `ErrorProp<Message>` | The one error the screen shows: a code and a message, set with `error.set(code, message)`, removed with `clear()`. |
| `Event`, `EventOf<T>` | An action a client fires: a code and the form data values it reads (`FormParam.asInt`, `asString`, `file`, ...). |
| `FieldProp<T>` | What the user types: `field(FormParam.asString("street"), "")` goes with the next event, `liveField(code, ...)` at once; the view writes it with `send.street(value)`, and a field that shows what is wrong with it is a `MarkedField` (`markedField`, its mark `scope.street.error`). |

Values a scope carries are equal by value: `ProductInfo` overrides `equals` and `hashCode`, so the same product loaded
again is no change and does not travel. Presentation structures such as `ProductInfo` keep public fields.

**What you write:** `XxxScope extends Scope`, in its own file next to the presenter, with a `CLASS_ID`, its props, one
`ErrorProp`, and its events.

**Rule to remember:** after `prop.set(...)` you do not call `scope.changed()`; the prop already asked for the redraw.

## 4. The presenter

This section gives the screen its behavior: it binds the events, reads the address, loads data and places the scope on the page.

The presenter extends `AbstractCubePresenter`, typed by your application and its scope, and creates the scope in its
constructor. It binds each event once, to a method reference with the same name as the field.

```java
public class ProductPresenter extends AbstractCubePresenter<StoreApplication, ProductScope> {

    public ProductPresenter(StoreApplication app) {
        super(app, new ProductScope());
        this.scope.onOpenProducts.bind(this::onOpenProducts);
        this.scope.onAddToCart.bind(this::onAddToCart);
        this.scope.onChangePrice.bind(this::onChangePrice);
        // ...
    }

    private void onOpenProducts() {
        new HomeKeys(this.app).flip();
    }

    private void onAddToCart(Integer quantity) {
        if (quantity == null) {
            this.scope.error.set(3, Messages.errorCartQuantityMalformed());
            return;
        }
        // ... adds to the cart, then flips to CartKeys
    }
```

`this.scope` is never `null`: the base class keeps the scope from the first line of the constructor.

### applyParameters: entering the place

The application calls `applyParameters` on every presenter along the path of a navigation. Here the presenter reads its
keys, loads the product when it changed, and shows its scope in the slot its parent offered.

```java
    @Override
    public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
        var keys = new ProductKeys(this.app, intent);
        var oldProductId = this.scope.product.get() != null ? this.scope.product.get().id : null;

        var newProductId = keys.productId() != null ? keys.productId() : oldProductId;
        if (newProductId == null) {
            // No usable id in the address: nothing to show; go to the home, with the intent in transit
            new HomeKeys(this.app, intent).flip();
            return false;
        }

        if (this.scope.product.get() == null || !Objects.equals(newProductId, oldProductId)) {
            // ... inside a try that turns product.NOT_FOUND into ProductNotFoundException
            var product = this.app.actions()
                    .run(new ProductQuery()
                            .withProductId(newProductId))
                    .product();
            this.scope.product.set(ProductInfo.of(product));
        }
        // ...
        keys.showInParent(this.scope);

        return true;
    }
```

1. Returning `false` stops the navigation (here, after redirecting with the intent in transit).
2. Throwing fails the navigation. The application undoes what the presenters changed in their props.
3. `showInParent` is a method of the Store's own `RootKeys`. It hands the scope to the slot the parent presenter offered
   with `withParentSlot(...)`. The parent keeps `public final Prop<Scope> content = prop("content")` and its view draws it.

### publishParameters: writing the address

`publishParameters` writes what the screen shows back into the intent, so the address and the Back button stay right.

```java
    @Override
    public void publishParameters(CubeIntent intent) {
        new ProductKeys(this.app, intent)
                .withProductId(this.scope.product.get() != null ? this.scope.product.get().id : null);
    }
```

### A load the screen does not wait for: Delivery

The product page loads its product inside the navigation, because there is nothing to show without it. A load the screen
can show without, such as the Home's product list, is a `Delivery`: the call runs off the turn of the actions and its
answer comes in a turn of its own.

```java
    private final Delivery<List<ProductInfo>> productsLoad = delivery(this.productsPanel.products::set,
            caught -> loadFailed("products", caught));
    // ...
        this.productsLoad.start(() -> actions.run(new ProductListQuery()
                .withLimit(1000))
                .products()
                // ...
                .toList());
```

That snippet is from `HomePresenter`. A start inside a navigation waits for its commit, and a released presenter gets no
answer (ADR 0044).

**What you write:** `XxxPresenter`, with the constructor binding events, `applyParameters`, and `publishParameters` when
the place has parameters.

**Rule to remember:** bind with `this::onXxx`, never a lambda; the presenter never creates a view.

## 5. The action

This section defines how the presenter asks the server for data: one immutable class per operation, with its REST contract.

An **action** lives in `xxx.api.<subject>` and is named by its subject and a verb. It holds private final request fields,
`withXxx(...)` methods that answer a copy, readers, a nested `Outcome` record, and a static `CONTRACT`. Its members
go from what it is to how it travels: the constants, the request, `Outcome`, the types it carries, and `Contract` last
(ADR 0119).

```java
public final class ProductQuery implements ApiAction<ProductQuery.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    private final Long productId;
    // ... constructors: public no-arg, private with every field

    public ProductQuery withProductId(Long productId) {
        return new ProductQuery(productId);
    }

    public Long productId() {
        return productId;
    }

    // ... contract() answers CONTRACT

    public record Outcome(ProductItem product, ApiTiming timing) {
    }

    /** {@code GET /products/{productId}}. */
    public static final class Contract extends ActionContract<ProductQuery, ProductItem, Outcome> {

        private final ActionParam<Long> productId = path("productId", ParamType.LONG, "The product");

        private Contract() {
            super(HttpMethod.GET, "/products/{productId}", "product", "One product, with its description",
                    ActionAnswer.of(ProductItem.CODEC, ProductItem.class), ProductStructs.Error.NOT_FOUND);
        }

        @Override
        protected void write(ActionRequest request, ProductQuery action) {
            request.set(productId, action.productId());
        }

        @Override
        protected ProductQuery read(ActionRequest request) {
            return new ProductQuery()
                    .withProductId(request.get(productId));
        }

        @Override
        protected Outcome outcome(ApiReply<ProductItem> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }
}
```

| Part | Role |
|------|------|
| `super(method, route, subject, summary, answer, errors...)` | The REST route and the errors the action may answer. |
| `path(...)`, `query(...)`, `body(...)` | The typed parameters and body. |
| `write` / `read` | Turn the action into a request and back. |
| `outcome` | Makes the `Outcome` from the reply: the body first, then the timing. |

Answers are records with a `JsonCodec` (`ProductItem.CODEC`) that an annotation processor writes from the record's
components at compile time (`@JsonRecord`), because the contract also compiles to TeaVM, where there is no reflection. A record used by more than one action of the subject, and the subject's error enum, go in
`ProductStructs`.

`ProductStructs.Error` is an enum implementing `ApiError`: each item has an HTTP status and a message
(`NOT_FOUND(404, "No such product.")`), and `subject()` answers `"product"`, so the code a client receives is
`product.NOT_FOUND`.

Every action is listed in `StoreApi.ALL`, together with the framework's session actions (`SessionApi.ALL`).

**What you write:** the action, its errors in `XxxStructs.Error`, and a line in your `XxxApi.ALL`.

**Rule to remember:** a `GET` opens no transaction; a write (`POST`, `PUT`, `PATCH`, `DELETE`) runs in one transaction
opened for it. No transaction crosses the network.

## 6. The implementation

This section makes the action do its work on the server, and decides who may do it.

Each action has one implementation in `xxx.api.impl`, made for each call from the call's `ApiContext`: what belongs to
the call (the context, the repositories) goes in its final fields, made in the constructor, and `run` takes the action
and answers the body alone.

```java
/** The catalog is for every signed-in user. */
public final class ProductQueryImpl implements ApiCall<ProductQuery, ProductItem> {

    private final ProductRepository products;

    public ProductQueryImpl(ApiContext context) {
        this.products = ProductRepository.BEAN.get();
    }

    @Override
    public ProductItem run(ProductQuery action) {
        var product = this.products.fetchById(action.productId(), AuxProductRows.projection());
        if (product == null) {
            throw new ApiException(ProductStructs.Error.NOT_FOUND);
        }
        return AuxProductRows.of(product);
    }
}
```

`ApiContext` gives the user (`requireUser()`, `requireRole(roles)`), the client's address, `language()`, `zone()`,
`today()`, and `header(name, value)` for a header of the answer. Authorization lives here: the constructor of an action for some
roles starts with `context.requireRole(...)`, and one that acts for its user keeps `context.requireUser().userId()`. The constructor runs before the call's transaction opens, so it only keeps what
it makes of the context and reads nothing. What every call shares goes in the factory it is registered with:
`context -> new XxxImpl(shared, context)`.

Register the implementation's constructor in its subject's class:

```java
public final class ProductApiImpls {

    public static ApiRegistry register(ApiRegistry registry) {
        return registry
                .register(br.com.wdc.store.api.product.ProductListQuery.CONTRACT, ProductListQueryImpl::new)
                .register(br.com.wdc.store.api.product.ProductQuery.CONTRACT, ProductQueryImpl::new)
                // ...
                .register(br.com.wdc.store.api.product.ProductImageUpdate.CONTRACT, ProductImageUpdateImpl::new);
    }
}
```

`StoreApiImpls.registry(...)` gathers the subjects and checks the result:

```java
        var registry = new ApiRegistry(StoreTransactions.BEAN::get, authenticator);
        ProductApiImpls.register(registry);
        PurchaseApiImpls.register(registry);
        SessionApiImpls.register(registry, StoreConfig::getAuthRequestsPerMinute);
        registry.requireExactly(StoreApi.ALL);
```

`requireExactly` stops the start when an action has no implementation, an implementation is not declared, or two
actions share a method and route.

A presenter that runs on the server gets a `LocalActionRunner` (`StoreApiImpls.actions(session)`): the same
implementation runs in the process, with no network. A presenter that runs in the browser (`teavm.web`) gets an
`HttpActionRunner`, which sends the same action over REST. The presenter code is the same in both cases.

**What you write:** `XxxImpl`, a line in `XxxApiImpls`, and your own `registry(...)` that ends with `requireExactly`.

**Rule to remember:** expected failures are `ApiException`s of a declared error; anything else reaches the client as
`api.INTERNAL`.

## 7. Texts and design tokens

This section keeps every user-visible word and every color out of the code.

Texts live in a JSON catalog, one folder per language, always both `en-US` and `pt-BR` in the Store:

`br.com.wdc.store.i18n/src/main/catalog/en-US/common.json`:

```json
  "product.addToCart": "Add to Cart",
  "product.changePriceQuestion": "Change the price of {product} from {from} to {to}?",
  "error.product.priceMalformed": "Enter the price as a number, such as 19.99.",
```

`br.com.wdc.store.i18n/src/main/catalog/pt-BR/common.json`:

```json
  "product.addToCart": "Adicionar ao carrinho",
  "product.changePriceQuestion": "Mudar o preço de {product} de {from} para {to}?",
  "error.product.priceMalformed": "Informe o preço como número, por exemplo 19.99.",
```

The generator writes `StoreMessages` (the keys) and `Messages` (one factory per text). A presenter puts a `Message`, never
a string, in the scope:

```java
        this.scope.error.set(4, Messages.errorProductPriceMalformed());
```

The view translates it in the user's language. A placeholder may declare its type (`{n,number}`, `{d,date}`), and a
count is one text with `{n, plural, ...}`.

Colors, spacing, radii and type live in `br.com.wdc.store.design/src/main/tokens/tokens.json` (W3C Design Tokens
format):

```json
    "primary": { "$value": "#0d66d0", "$description": "Brand blue: buttons, links, the selected item" },
```

The React stylesheet of the product page reads them from the generated Sass file:
`@use "../../../scss/generated/tokens" as *;`, then `$color-surface-muted`. The view never writes a class in a
string: it takes each one from the module's sel, `product-sel.ts`, which loads `product.scss` and adds its classes to
the page's (`moduleSel`, ADR 0122), so `className={Sel.descText}` is checked by the compiler.

**What you write:** new keys in every language of the catalog; tokens in `tokens.json`.

**Rule to remember:** no user-visible literal in a view or a presenter.

## 8. Generating the clients' contract and texts

This section turns your scopes, catalog and tokens into typed code for every client, and keeps it in step.

The framework's generators live in `framework-codegen`. The Store configures them in one class,
`br.com.wdc.store.scripts.codegen.StoreCodegen`, and runs them from `fontes/`:

```bash
mvn exec:java -pl br.com.wdc.store/br.com.wdc.store.scripts \
    -Dexec.mainClass="br.com.wdc.store.scripts.codegen.StoreCodegen" -Dexec.args="contract messages"
```

| Argument | Generator | Writes |
|----------|-----------|--------|
| `contract` | `GenerateViewContract` | Per top-level scope: its state type and emitter, for React (`generated/contract`), Flutter and the Java clients (`<client>.contract`) |
| `messages` | `GenerateMessages` | `StoreMessages`, `Messages`, `messages.ts`, `messages.dart` |
| `tokens` | `GenerateDesignTokens` | Java, Sass, Dart and CSS tokens |
| `openapi` | `GenerateOpenApi` | `docs/openapi.json`, from the actions' contracts |

With no argument it runs all of them except `jooq`. The generated files are committed. Guard tests in
`br.com.wdc.store.tests` fail while one is stale, missing or left over: `ViewContractTest`, `MessagesCatalogTest`,
`DesignTokensTest` and `OpenApiSpecTest`.

For `ProductScope`, the contract generator writes this TypeScript:

```ts
export type ProductState = { product?: ProductInfo; error?: ScopeError; priceEditable?: boolean /* ... */ }

export class ProductEmitter {
  static readonly CLASS_ID = "48b693f67410"
  // ...
  readonly onAddToCart = (quantity: number): void => {
    const { vsid } = this.view
    bridge.setFormField(vsid, "p.quantity", quantity)
    bridge.submit(vsid, 2)
  }
}
```

The event code `2` and the form name `p.quantity` appear only here. A view never writes them.

**What you write:** your own `XxxCodegen` with the paths of your modules, and the same four guard tests.

**Rule to remember:** after changing a scope, the catalog, the tokens or an action, run the generator and commit its output.

## 9. The view

This section draws the scope in one technology. Only this step changes between React, Vaadin, SWT, TeaVM and Flutter.

### React (remote shell)

The React view reads the generated `ProductState` and sends through the generated `ProductEmitter`. The Store's product
view is a class:

```tsx
import bridge, { type ViewProps, BaseViewClass } from "@root/bridge"
import { t, tm } from "@root/utils/I18n"
import { ProductEmitter, type ProductState } from "@root/generated/contract/presenter/restricted/products/ProductScope"

type ProductViewState = ProductState & { quantity?: number }

export default class ProductView extends BaseViewClass<ProductEmitter, ProductViewState> {
  override render({ className }: ViewProps) {
    const { scope } = this
    const product = scope.product ?? DefaultProduct
    return (
      <div className={clsx(Sel.pageScrollRoot, className)}>
        <h5 className={Sel.title}>{product.name}</h5>
        {/* ... */}
        <Button variant="accent" size="l" onClick={this.emitAddToCart}>
          {t("product.addToCart")}
        </Button>
        {scope.error && <span className={Sel.alertErrorText}>{tm(scope.error.message)}</span>}
      </div>
    )
  }

  readonly emitAddToCart = () => {
    this.send.onAddToCart(this.scope.quantity ?? 1)
  }
}
```

A function component binds the same way with a hook:
`const { scope, send } = bridge.bindView(props, ProductEmitter)`.

The view registers under its emitter, in `remote.shell.react/src/scripts/index.tsx`:

```ts
bridge.register(ProductEmitter, ProductView)
```

`t(key)` translates a fixed text; `tm(message)` translates a `Message` the presenter sent.

### Vaadin (local)

A Vaadin view runs in the same process as the presenter. It receives the `ProductScope` itself, reads its props and runs
its events directly.

```java
public class ProductViewVaadin extends AbstractViewVaadin<ProductScope> {

    @Override
    public void doUpdate() {
        // ...
        if (this.priceOldValue != this.scope.product.get().price) {
            this.priceElm.setText(I18n.price(this.scope.product.get().price));
            this.priceOldValue = this.scope.product.get().price;
        }
        this.priceEditElm.setVisible(Boolean.TRUE.equals(this.scope.priceEditable.get()));
        // ...
    }

    private void emitBuyClicked() {
        var quantity = this.quantityElm.getValue();
        // ...
        this.scope.onAddToCart.run(quantity);
    }
}
```

It registers in the application's catalog of views, scope class to factory (`StoreVaadinApplication.VIEWS`):
`Map.entry(ProductScope.class, (app, s) -> new ProductViewVaadin(app, (ProductScope) s))`.

Both views draw the same scope and fire the same event. The presenter did not change.

**What you write:** one view per scope per technology, registered under the scope's emitter or class.

**Rule to remember:** a view reads with `get()` and fires events; it holds no rule. The technology releases a view its
parent stopped drawing; presenters never release views.

## 10. The test

This section checks the screen's behavior with no browser and no network, against the real actions.

`framework-cube-test` gives a test host: `TestHost` is the client of the application under test (the history, the
storages, a fixed clock, the calls off the turn held or run at once), `TestViews` makes a mock view per scope, and
`TestDialogs` answers the dialog on screen. The Store's test application installs them:

```java
public class StoreApplicationMock extends StoreApplication {

    public final TestHost host = new TestHost(this);

    private final TestViews<AbstractViewMock<?>> views = new TestViews<AbstractViewMock<?>>()
            .register(RootScope.class, s -> new RootViewMock(this, s))
            .register(ProductScope.class, s -> new ProductViewMock(this, s))
            // ...
            ;

    public StoreApplicationMock(ActionsOf actionsOf) {
        super(actionsOf);
        this.useHost(this.host);
    }

    public AbstractViewMock<?> viewOf(Scope scope) {
        return this.views.viewOf(scope);
    }
}
```

A test signs in, opens the product (its helper `openProductAs` fires the login's and the Home's events), fires events on
the scope as a view would, and reads the props. A confirmation is answered with `this.app.answer(true)`, which calls
`TestDialogs.answer`.

```java
public class ProductPriceEditingTest extends BasePresentationTest {

    @Test
    public void aPriceThatIsNotANumber_isTold() {
        var productView = openProductAs("admin");

        productView.scope.onChangePrice.run("twelve");

        assertEquals(4, productView.scope.error.code());
        assertEquals("error.product.priceMalformed", productView.scope.error.message().key());
        assertEquals(16.0, productView.scope.product.get().price, 0.0);
    }
    // ...
}
```

`BasePresentationTest` makes a fresh `StoreApplicationMock` before each test and releases it after. The actions run
through the test environment, against an H2 database in memory, so the test covers the presenter, the action and its
implementation together.

**What you write:** a test application that installs `TestHost` and `TestViews`, one mock view per scope, and tests that
drive scopes through their events.

**Rule to remember:** test through the scope, the way a view uses it: fire events, read props.

## 11. Where to go next

This section points you to the references for each piece you have just written.

| To learn more about | Read |
|---------------------|------|
| Scopes, presenters, segments, child presenters, navigation and its undo | [presentation-guide.md](presentation-guide.md) |
| Actions, contracts, errors, transactions, progress reports | [actions-guide.md](actions-guide.md) |
| Running presenters on a server, locally, or remotely; the hosts | [hosting-guide.md](hosting-guide.md) |
| The test host, holding calls off the turn, the undo probe | [testing-guide.md](testing-guide.md) |
| Sign-in, sessions and roles | [security-guide.md](security-guide.md) |
| Every term used here | [glossary.md](glossary.md) |
| Why things are the way they are | [the architecture decision records](../../../docs/adr/README.md) |

The decisions behind the steps: [0041](../../../docs/adr/0041-presenters-reach-the-server-through-actions.md) (actions),
[0046](../../../docs/adr/0046-the-client-side-holds-no-server-code.md) (no server code on the client),
[0060](../../../docs/adr/0060-an-action-declares-its-contract-and-the-application-runs-it.md) (the contract),
[0044](../../../docs/adr/0044-a-load-runs-off-the-turn-of-the-actions.md) (deliveries),
[0051](../../../docs/adr/0051-the-generated-contract-sends-the-events-and-types-the-state.md) (the generated contract),
[0107](../../../docs/adr/0107-presenters-are-tested-on-a-test-host.md) (the test host).
