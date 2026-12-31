# Writing an action

A screen that needs something from the server gets it through an **action**. This guide shows how to write one: the action class, its contract, its errors, its implementation, how a presenter runs it, what happens when a write is sent twice, and how a long action reports its progress.

It assumes you have written a screen ([tutorial.md](tutorial.md)) and know what a presenter is. The examples come from the WDC Store (`br.com.wdc.store.api`, `br.com.wdc.store.api.impl`) and from the sample actions in the tests of `framework-api-server` (`api.server.sample`).

## Contents

1. [What an action is](#1-what-an-action-is)
2. [The action class](#2-the-action-class)
3. [The contract](#3-the-contract)
4. [Errors](#4-errors)
5. [The implementation](#5-the-implementation)
6. [Running it](#6-running-it)
7. [A write sent again](#7-a-write-sent-again)
8. [An action that reports its progress](#8-an-action-that-reports-its-progress)
9. [The OpenAPI document](#9-the-openapi-document)
10. [Testing an action both ways](#10-testing-an-action-both-ways)

---

## 1. What an action is

This section tells you what an action is and where it sits between a presenter and the database.

An action is one thing a screen asks of the server: read a product, change a price, record a purchase, sign in. It is a small immutable class with the request as its fields and a contract that says how it goes over REST. The presenter hands it to the application's runner and gets back the action's `Outcome`. It never learns whether the action ran in the same process or across the network.

Presenters never touch repositories. A presenter may run in the browser (TeaVM) or on a phone, where there is no database. Through actions, the same presenter code works everywhere, and every access to the data has a name, a route, an authorization rule and a test of its own ([ADR 0041](../../../docs/adr/0041-presenters-reach-the-server-through-actions.md), [ADR 0060](../../../docs/adr/0060-an-action-declares-its-contract-and-the-application-runs-it.md)).

```mermaid
flowchart LR
    P["Presenter"] -->|"app.actions().run(action)"| R{"ActionRunner"}
    R -->|"in process: LocalActionRunner"| I["ApiInvoker"]
    R -->|"over REST: HttpActionRunner"| T["SessionTransport"]
    T -->|"HTTP /api/..."| D["JavalinApiRoutes → ApiDispatcher"]
    D --> I
    I -->|"user, transaction, errors"| X["XxxImpl (ApiCall)"]
    X -->|"Xxx.BEAN.get()"| DB["Repositories"]
```

Both paths end in the same `ApiInvoker` and the same implementation. The invoker resolves the user, opens the transaction of a write and turns failures into the errors the action declares.

**Rules**

- A presenter reaches the server only through actions, never through a repository or a service.
- Name an action by its subject and a verb: `ProductQuery`, `ProductPriceUpdate`, `PurchaseCreate`, `SignIn`.
- Put it in a package per subject of the application's API module: `br.com.wdc.store.api.product`, `br.com.wdc.store.api.purchase`.
- The API module holds no server code. The Store's build refuses it (the `no-server-code` enforcer rule, [ADR 0046](../../../docs/adr/0046-the-client-side-holds-no-server-code.md)).

## 2. The action class

This section shows the shape every action class has: its fields, its copies, its readers and its `Outcome`.

`ProductQuery` reads one product:

```java
public final class ProductQuery implements ApiAction<ProductQuery.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    private final Long productId;

    public ProductQuery() {
        this(null);
    }

    private ProductQuery(Long productId) {
        this.productId = productId;
    }

    /** The product. */
    public ProductQuery withProductId(Long productId) {
        return new ProductQuery(productId);
    }

    public Long productId() {
        return productId;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /**
     * What it answers.
     *
     * @param product the product
     * @param timing  how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(ProductItem product, ApiTiming timing) {
    }

    public static final class Contract extends ActionContract<ProductQuery, ProductItem, Outcome> {
        // section 3
    }
}
```

### The Outcome

The `Outcome` is a record nested in the action ([ADR 0049](../../../docs/adr/0049-an-action-answers-its-outcome.md)):

| Answer | `Outcome` |
|---|---|
| A body | the body first, then the timing: `Outcome(ProductItem product, ApiTiming timing)` |
| No body | the timing alone: `ProductImageUpdate.Outcome(ApiTiming timing)` |
| A value from a header | a component of its own: `ItemQuery.Outcome(Item item, String source, ApiTiming timing)` |

`ApiTiming(server, total)` holds the time the server took (read from `Server-Timing: action;dur=…`) and the time of the whole call as the caller saw it.

The sample `ItemQuery` reads a header. The implementation puts it with `context.header(ItemQuery.SOURCE_HEADER, "memory")`, and the contract reads it in `outcome`:

```java
@Override
protected Outcome outcome(ApiReply<Item> reply) {
    return new Outcome(reply.body(), reply.header(SOURCE_HEADER), reply.timing());
}
```

### Where structures go

A subject's package holds its actions and one `XxxStructs` class, nothing else ([ADR 0048](../../../docs/adr/0048-an-action-holds-its-own-structures.md)):

| Used by | Goes in | Store examples |
|---|---|---|
| One action | a record nested in that action | `PurchaseCreate.PurchaseLine`, `PurchaseCreate.Checkout`, `ReceiptQuery.Receipt`, `ProductPriceUpdate.NewPrice` |
| Several actions of the subject | a record nested in `XxxStructs` | `ProductStructs.ProductItem`, `SessionStructs.SignedIn` |
| The subject's failures | the enum `XxxStructs.Error` | `ProductStructs.Error`, `PurchaseStructs.Error` |
| Every subject | the framework's `Api` | `Api.Error` |

Each record carries its own `JsonCodec` (`public static final JsonCodec<ProductItem> CODEC`). The contract compiles to the browser with TeaVM, so nothing on the client reads classes by reflection: the codec is generated at compile time from the record's components ([ADR 0134](../../../docs/adr/0134-a-records-codec-is-generated-from-its-components.md)). Mark the record `@JsonRecord`, and hand out the codec the annotation processor writes for it, named after the record's enclosing types and its own name:

```java
@Schema(description = "A product as a screen shows it")
@JsonRecord
public record ProductItem(
        @Schema(description = "The product's id") Long id,
        @Schema(description = "The product's name") String name,
        @Schema(description = "What one unit costs now, in US dollars") Double price,
        @JsonField(omitNull = true)
        @Schema(description = "The product's description; absent in a list, and when it has none")
        String description) {

    public static final JsonCodec<ProductItem> CODEC = ProductStructsProductItemCodec.INSTANCE;

}
```

The JSON name is the component's; `null` writes `null`; a name the record has no component for is skipped; a list absent or `null` reads as empty, and a `null` item of a list is refused. A component that does not follow these takes `@JsonField`: `required = true` (refused with `api.INVALID_INPUT`, written or read, when missing, `null` or blank), `name = "..."` (another name in the JSON), `omitNull = true` (a `null` left out), `nullable = true` (a list absent or `null` reads as `null`, `[]` as empty: a change whose list, left out, keeps what there is). `@JsonRecord(what = "the credentials")` names the record in the refusal ("The field 'proof' of the credentials is required"). The OpenAPI document follows the same annotations.

A component is a text, `Long`, `Integer`, `Boolean`, `Double`, `byte[]`, `LocalDate`, `LocalDateTime`, `LocalTime` (ISO text), `SortTerm<F>`, an enum, a type with a static `CODEC` (another record), or a `List` of them; anything else is a compile error on the component. A record that needs another type keeps a codec written by hand (`ApiErrorBody`, whose `params` is a map). The module that declares the records takes the processor:

```xml
<dependency>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-api-processor</artifactId>
    <scope>provided</scope>
</dependency>
<!-- and in maven-compiler-plugin's configuration: <proc>full</proc> -->
```

**Rules**

- Request fields are `private final`. Each `withXxx(...)` answers a new copy; each `xxx()` reads a field.
- `contract()` answers the static `CONTRACT`.
- The members come from what the action is to how it travels ([ADR 0119](../../../docs/adr/0119-an-action-lists-its-members-from-what-it-is-to-how-it-travels.md)):
  1. the constants (`ROLES` and the others), then `CONTRACT`, the last of the statics, so it is made after every constant it may read;
  2. the request: its fields, its constructors, each `withXxx` next to its `xxx()` in the order of the fields, then `contract()`;
  3. the `Outcome`;
  4. the types the action carries: the request's, then the answer's (a type before the types it holds), then what it reports;
  5. the `Contract`, always last.
- The `Outcome` is a nested record: the body first (when there is one), header values next, `ApiTiming` last.
- An action that holds a list keeps an unmodifiable copy (`List.copyOf`), as `ItemSearch` does.
- Every record that travels is a `@JsonRecord` with its generated `CODEC`, and has `@Schema` annotations (section 9).

## 3. The contract

This section shows how the contract declares the route, the parameters, the body, the answer and the errors, and how it turns an action into a request and back.

The contract is the action's nested `Contract`, an `ActionContract<Action, Body, Outcome>`. Both sides read it: the client to send the request, the server to read it back. `ProductPriceUpdate` has a path parameter and a body:

```java
public static final class Contract extends ActionContract<ProductPriceUpdate, ProductItem, Outcome> {

    private final ActionParam<Long> productId = path("productId", ParamType.LONG, "The product");
    private final ActionBody<NewPrice> price = body(NewPrice.CODEC, NewPrice.class, "The new price");

    private Contract() {
        super(HttpMethod.PUT, "/products/{productId}/price", "product",
                "Changes the price of a product (roles ADMIN or MANAGER)",
                ActionAnswer.of(ProductItem.CODEC, ProductItem.class), Api.Error.FORBIDDEN,
                ProductStructs.Error.NOT_FOUND, ProductStructs.Error.INVALID_PRICE);
    }

    @Override
    protected void write(ActionRequest request, ProductPriceUpdate action) {
        request.set(productId, action.productId());
        request.setBody(price, new NewPrice(action.price()));
    }

    @Override
    protected ProductPriceUpdate read(ActionRequest request) {
        return new ProductPriceUpdate()
                .withProductId(request.get(productId))
                .withPrice(request.body(price)
                        .price());
    }

    @Override
    protected Outcome outcome(ApiReply<ProductItem> reply) {
        return new Outcome(reply.body(), reply.timing());
    }
}
```

### The constructor

`super(method, route, subject, summary, answer, errors...)`:

| Argument | What it is |
|---|---|
| `method` | `HttpMethod.GET`, `POST`, `PUT`, `PATCH` or `DELETE`. `GET` reads; the others write (section 6) |
| `route` | under the API's base (`/api`), `/` first, `{name}` for a path parameter |
| `subject` | the subject, as its errors': `product`. It becomes the tag in the OpenAPI document |
| `summary` | one line for whoever reads the API's description |
| `answer` | the body of the answer (table below) |
| `errors` | the failures it may answer (section 4) |

| `ActionAnswer` | Body | Over REST |
|---|---|---|
| `of(codec, type)` | one JSON value, always there | `200`; no body is the server's mistake |
| `optional(codec, type)` | one JSON value, or none | `200`, or `204` read as `null` |
| `listOf(itemCodec, type)` | a JSON list | `200` |
| `bytes()` | bytes, not JSON | `200`, `application/octet-stream` |
| `none()` | nothing (`Void`) | `204` |

### Parameters and body

Each parameter is a typed field of the contract:

| Declaration | Where | Absent |
|---|---|---|
| `path(name, type, doc)` | a `{name}` of the route | refused: a path parameter is required |
| `query(name, type, doc)` | `?name=value` | `null` |
| `queryList(name, type, doc)` | `?name=1&name=2` | an empty list |
| `sortList(name, Fields.values(), max, doc)` | a list's order, a term each: `?sort=BALANCE:desc&sort=NAME` | no terms |
| `body(codec, type, doc)` | the JSON body; at most one, never on a `GET` | refused with `api.INVALID_INPUT` |

`ParamType` gives the type of a parameter: `STRING`, `LONG`, `INT`, `DOUBLE`, `BOOLEAN`, or `enumOf(Values.values(), Values::valueOf)`. `sortOf(Fields.values())` is a term of a list's order (`SortTerm`, [ADR 0125](../../../docs/adr/0125-a-lists-order-is-typed-terms-from-the-address-to-the-criteria.md)): `NAME` or `NAME:desc`, by the enum's names; a list of them is `sortList`, which refuses a field the enum lacks, another direction or more than `max` terms. A list takes a count, `upTo(n)`. A number may take bounds, `atLeast(n)` and `atMost(n)`. They go in the OpenAPI document and a request out of range is refused ([ADR 0065](../../../docs/adr/0065-the-api-refuses-what-it-documents-and-keeps-its-secret-in-a-file-of-its-own.md)):

```java
private final ActionParam<Integer> page = query("page", ParamType.INT, "The page, from 1; 1 when absent")
        .atLeast(1);
private final ActionParam<List<Long>> productId = queryList("productId", ParamType.LONG,
        "The products, once each: ?productId=1&productId=2");
```

### Other declarations

Call these in the contract's constructor, after `super(...)`:

| Call | Effect |
|---|---|
| `markPublic()` | the action runs without a session; its implementation gets no user, whatever token comes |
| `keepNoAnswer()` | a copy of this write runs again instead of getting the first answer (section 7) |
| `reports(codec, type, doc)` | the action reports its progress (section 8) |
| `describe(text)` | a longer description for the OpenAPI document |

### write, read, outcome

- `write(request, action)` puts the action's fields where they go: `request.set(param, value)`, `request.setBody(body, value)`.
- `read(request)` builds the action again: `new Xxx().withX(request.get(param))`.
- `outcome(reply)` makes the `Outcome`: `new Outcome(reply.body(), reply.timing())`.

All three are one straight line. A variation (another route, another answer) is another action.

### Required fields

A field the request needs is refused by the contract or by its codec, never checked by hand in the implementation. A missing path parameter or body is refused by `ActionRequest`. A required field inside a body is marked `@JsonField(required = true)`, and its generated codec refuses it when it is missing or `null`, both when it writes and when it reads (a codec written by hand calls `Codecs.required`). `PurchaseCreate.Checkout` does it for its id:

```java
@JsonRecord(what = "the checkout")
public record Checkout(
        @JsonField(required = true) @Schema(description = "...") String checkoutId,
        ...) {
```

Either way, the caller gets `api.INVALID_INPUT` with a message that names the field.

### validate() and the list of actions

`validate()` refuses an unsound contract, naming what is wrong:

- a route that is not `/segment[/segment...]`;
- route variables that are not exactly its path parameters;
- a `GET` with a body;
- an error declared twice.

The server validates every contract at start, and a runner validates one before its first call. Every action of the application is listed once, in one list. The Store's is `StoreApi.ALL`, which ends with the framework's session actions:

```java
public static final List<ActionContract<?, ?, ?>> ALL = Stream.concat(Stream.of(
        ProductListQuery.CONTRACT,
        ProductPricesQuery.CONTRACT,
        ProductQuery.CONTRACT,
        ProductPriceUpdate.CONTRACT,
        ProductImageUpdate.CONTRACT,
        PurchasesPageQuery.CONTRACT,
        ReceiptQuery.CONTRACT,
        PurchaseCreate.CONTRACT), SessionApi.ALL.stream())
        .<ActionContract<?, ?, ?>>map(contract -> contract)
        .toList();
```

**Rules**

- One contract per action, in its static `CONTRACT`, with a private constructor.
- Parameters and the body are typed fields of the contract, each with a doc.
- A required field is refused by the contract or by `Codecs.required`, with `api.INVALID_INPUT`.
- A new action goes in the application's list (`StoreApi.ALL`) and gets an implementation (section 5). The server refuses to start otherwise.
- No route starts with `/tasks`: that is where tasks are followed (section 8).

## 4. Errors

This section shows how an action declares the failures it may answer, and what the caller gets for each.

An expected failure is an item of an enum that implements `ApiError`. Each subject has one, nested in its `XxxStructs`:

```java
public enum Error implements ApiError {

    /** No such product. */
    NOT_FOUND(404, "No such product."),

    /** A price that is missing, not more than zero, above the highest one, or with a fraction of a cent. */
    INVALID_PRICE(400, "The price must be more than zero, at most one million dollars, in whole cents."),

    /** An image that is missing, larger than the largest one, or not a PNG or a JPEG. */
    INVALID_IMAGE(400, "The image must be a PNG or a JPEG of at most 2 MB.");

    // the constructor keeps status and message; status() and message() answer them

    @Override
    public String subject() {
        return "product";
    }
}
```

The code is the subject and the item's name: `product.NOT_FOUND`. `subject()` is a literal because a client compiled to JavaScript keeps no class names. The message is English, for a REST client and for the log. A screen shows the failure by its code, from its text catalog.

The implementation throws `new ApiException(item)`, or `new ApiException(item, Map.of("name", value))` with parameters a screen fills its text with. Over REST the failure travels as `{"code", "message", "params"}` (`ApiErrorBody`), and the client throws the same `ApiException` again. In the process, the caller gets it as it was thrown.

### The common errors

`Api.Error` holds the failures every application shares, with the subject `api`:

| Item | Status | The action must declare it |
|---|---|---|
| `SESSION_EXPIRED` | 401 | no |
| `FORBIDDEN` | 403 | **yes** |
| `INVALID_INPUT` | 400 | no |
| `NOT_FOUND` | 404 | **yes** |
| `METHOD_NOT_ALLOWED` | 405 | no |
| `IN_PROGRESS` | 409 | no |
| `TOO_MANY_REQUESTS` | 429 | **yes** |
| `UNAVAILABLE` | 503 | no |
| `INTERNAL` | 500 | no |

`Api.Error.isDeclaredByTheAction()` is `true` for the three in bold. They say something about the action itself, so its contract lists them and the OpenAPI document shows them.

### What the invoker lets out

The `ApiInvoker` handles what leaves an implementation in two steps ([ADR 0061](../../../docs/adr/0061-a-failure-says-only-what-the-action-declares-and-a-write-that-gives-credentials-keeps-no-answer.md)). First it translates the failure:

| The implementation throws | The caller gets | Message |
|---|---|---|
| `ApiException(item)` | that item | the exception's |
| `AccessDeniedException` | `api.FORBIDDEN` | the item's own |
| `NotFoundException` | `api.NOT_FOUND` | the item's own |
| `TooManyRequestsException` | `api.TOO_MANY_REQUESTS`, with `seconds` when known (and `Retry-After` over REST) | the item's own |
| `InvalidRequestException` | `api.INVALID_INPUT` | **the exception's detail**: it says what to change |
| the database out of reach (`DatabaseOutage.isOutage`) | `api.UNAVAILABLE` | the item's own |
| anything else | `api.INTERNAL` | the item's own; the detail stays in the log |

Then it checks the result against the contract (`ActionContract.declares`). An item the action declares, or a common one it need not declare, goes out as it is. Anything else is the server's mistake: it is logged and the caller gets `api.INTERNAL`. That includes `FORBIDDEN`, `NOT_FOUND` and `TOO_MANY_REQUESTS` when the contract does not list them.

On the client, `HttpActionRunner` throws the declared item or the `Api.Error` of the code it got. A code the action does not declare becomes `api.INTERNAL`. An answer without a failure body is the common error of its status (503 `api.UNAVAILABLE`, 429 `api.TOO_MANY_REQUESTS`…); a gateway's 502 or 504 is `api.UNAVAILABLE`, anything else `api.INTERNAL`.

**Rules**

- One error enum per subject, `XxxStructs.Error implements ApiError`, with `subject()` as a literal.
- Declare in the contract every item of the subject the action may answer, and `FORBIDDEN`, `NOT_FOUND` or `TOO_MANY_REQUESTS` when it may answer them.
- Prefer an error of the subject to `api.NOT_FOUND`: the Store's absent product is `product.NOT_FOUND`.
- Throw `ApiException` for an expected failure. Let anything else go: the invoker logs it and answers `api.INTERNAL`.
- Every code has a text in the application's catalog, so a screen never shows what the server wrote for its log.

## 5. The implementation

This section shows how to write the server side of an action, decide who may run it, and register it.

Each action has one implementation in the server-only module (`br.com.wdc.store.api.impl`, a package per subject). It is made for each call from the call's `ApiContext` ([ADR 0137](../../../docs/adr/0137-an-implementation-is-made-for-each-call.md)): an `ApiCall<Action, Body>`, whose constructor keeps what belongs to the call in final fields (the context, the repositories, what it makes of them) and whose `run(action)` answers the body alone. The contract makes the `Outcome`. Its steps are instance methods that read the fields, with no parameter to hand them on.

```java
public final class ProductPriceUpdateImpl implements ApiCall<ProductPriceUpdate, ProductItem> {

    private final ProductRepository products;

    public ProductPriceUpdateImpl(ApiContext context) {
        context.requireRole(ProductPriceUpdate.ROLES);   // who may: before the transaction opens
        this.products = ProductRepository.BEAN.get();
    }

    @Override
    public ProductItem run(ProductPriceUpdate action) {
        if (!isValid(action.price())) {
            throw new ApiException(ProductStructs.Error.INVALID_PRICE);
        }

        // one statement: no row changed is a product that does not exist
        var changed = this.products.update(new Product()
                .withId(action.productId())
                .withPrice(action.price()), null, new Product()
                        .withPrice(PV.f64));
        if (!changed) {
            throw new ApiException(ProductStructs.Error.NOT_FOUND);
        }

        return AuxProductRows.of(this.products.fetchById(action.productId(), AuxProductRows.projection()));
    }
}
```

The constructor runs before the call's transaction opens: it keeps what it makes of the context and reads nothing, and the reads are `run`'s. What every call shares (a limit, a service) goes in the factory, which hands it to each one: the framework's sign-in is registered as `context -> new SignInImpl(addressLimit, context)`.

### The context

`ApiContext` is built by the invoker for each call:

| Member | What it gives |
|---|---|
| `user()` | the signed-in user (`SecurityContext`: `userId()`, `userName()`, `roles()`), resolved from the access token, never read from the request; `null` for a public action |
| `requireUser()` | the user, or `api.SESSION_EXPIRED` |
| `requireRole(roles)` | the user, who must hold one of `roles`; `api.FORBIDDEN` otherwise |
| `clientAddress()` | the caller's address: over REST the client's (behind a trusted proxy, the one it tells); in the process the one the application gives its runner, or `null` |
| `language()` | the call's language, one of the server's, as its tag ([ADR 0101](../../../docs/adr/0101-the-client-tells-its-language-and-time-zone-and-the-application-has-a-clock.md)); code that decides by language compares the catalog's `Language` constants (`Language.match(tag)`), never the text |
| `zone()`, `clock()`, `today()` | the call's time zone, the clock of "now" in it, and today's date there |
| `header(name, value)` | puts a header in the answer, for the `Outcome` to read |
| `progress(action)` | where an action that reports sends its reports (section 8) |

The language and the zone are the client's input. Use them for what the action shows, never for what the user may do.

### Who may do it

Authorization lives in the implementation, for its one use ([security-guide.md](security-guide.md#3-authorizing-your-actions)):

- Take the user from the context, never from the request. A purchase is the session user's, whatever the request says.
- Look up a row by its id **and** its owner, so another user's row is simply not found (`ReceiptQueryImpl` keeps `context.requireUser().userId()` in a field, made in its constructor, and filters by `withUserId(this.userId)`).
- An action for some roles declares them on the action, `public static final Set<String> ROLES = Set.of("ADMIN", "MANAGER")`, and its implementation's constructor starts with `context.requireRole(Xxx.ROLES)` ([ADR 0050](../../../docs/adr/0050-an-action-for-some-roles-declares-and-checks-them.md)); one that acts for its user keeps `context.requireUser().userId()` in a field made there. The check comes first, before the call's transaction opens, so a refusal costs no transaction and a user who may not learns nothing about the data either ([ADR 0163](../../../docs/adr/0163-who-may-is-decided-before-the-transaction.md)). The contract lists `Api.Error.FORBIDDEN`.
- A screen reads the same `ROLES` to offer only what the user may do (`subject.holdsAny(ProductPriceUpdate.ROLES)`). That decides nothing: the server checks again.

### Reaching the data

The implementation reaches the repositories through their holders, `XxxRepository.BEAN.get()`. It does not open transactions: the invoker does it for a write (section 6). It builds its criteria and its projection itself, so the client cannot ask for a row or a field the action does not reach.

### Code several implementations share

What two or more implementations of a subject share goes in support classes of the subject's package, package-private, one role each ([ADR 0120](../../../docs/adr/0120-an-implementations-shared-code-has-one-role-per-class-grouped-by-a-prefix.md)). Code only one implementation uses stays in its `XxxImpl`. The prefix `Aux` lists them together, apart from the implementations:

| Role | Name | What it does |
|---|---|---|
| Mapping | `AuxXxxRows` | the projections, and an entity into the API's structure |
| Reading what a write receives | `AuxXxxFieldsReader` | checks and normalizes what a write sends, throwing the errors the action declares |
| Reading what a query receives | `AuxXxxFilters` | the request's filters as the repository's criteria, and its order: the request's `sortList` terms become the criteria's with `SortTerm.as(terms, Field.class)`, the two enums of the same names, no `switch` |
| Lookup | `AuxXxxLookup` | finds the entity, or throws the subject's `NOT_FOUND` |
| A rule | `Aux` + the rule | one rule |

A mapping is pure, so it is static. The Store's `AuxProductRows` gives the projection the product's actions read and the `ProductItem` a product becomes:

```java
final class AuxProductRows {

    static Product projection() { ... }

    static ProductItem of(Product product) { ... }
}
```

What reads the repositories is an object made per call, which takes what it needs in its constructor, so its signature says it reaches the database. A class past about 200 lines most likely holds more than one role. One another subject uses is `public`, and its javadoc says who uses it; what every subject needs goes to the module's common package, with no prefix.

### Registration

Each subject registers its implementations in an `XxxApiImpls` class:

```java
public static ApiRegistry register(ApiRegistry registry) {
    return registry
            .register(ProductListQuery.CONTRACT, ProductListQueryImpl::new)
            .register(ProductQuery.CONTRACT, ProductQueryImpl::new)
            .register(ProductPricesQuery.CONTRACT, ProductPricesQueryImpl::new)
            .register(ProductPriceUpdate.CONTRACT, ProductPriceUpdateImpl::new)
            .register(ProductImageUpdate.CONTRACT, ProductImageUpdateImpl::new);
}
```

The application's gathering class builds the registry, registers every subject and starts it. The Store's is `StoreApiImpls.registry`:

```java
var registry = new ApiRegistry(StoreTransactions.BEAN::get, authenticator);
ProductApiImpls.register(registry);
PurchaseApiImpls.register(registry);
SessionApiImpls.register(registry, StoreConfig::getAuthRequestsPerMinute);
registry.requireExactly(StoreApi.ALL);
registry.invoker()
        .setLocales(ApiLocales.of(StoreMessages.DEFAULT_LANGUAGE, StoreMessages.LANGUAGES));
```

`requireExactly(list)` validates every contract and stops the start when:

- an action of the list has no implementation;
- an implementation is for an action not in the list;
- two contracts take the same method and route;
- an `ApiAction.Reporting` declares no reports, or a contract declares reports for an action that is not one;
- a route is under `/tasks`.

After it, the registry takes no more implementations.

**Rules**

- One `XxxImpl implements ApiCall<Xxx, Body>` per action, registered by its constructor (`XxxImpl::new`), made for each call: the call's state in final fields, `run(action)` answering the body alone (`null` for none). What every call shares goes in the factory (`context -> new XxxImpl(shared, context)`).
- The constructor keeps what it makes of the context and reads nothing: it runs before the transaction opens.
- Decide who may do it in the implementation, from `context.user()`; check `ROLES` first.
- Reach repositories through `BEAN`; never demarcate transactions.
- What several implementations share goes in package-private `AuxXxx...` classes, one role each.
- Register it in its subject's `XxxApiImpls`. The application starts the registry with `requireExactly` over its list.

## 6. Running it

This section shows how a presenter runs an action, and what each runner does on the way.

A presenter runs an action through its application's runner and reads the `Outcome`. From `ProductPresenter`:

```java
var product = this.app.actions()
        .run(new ProductPriceUpdate()
                .withProductId(productId)
                .withPrice(price))
        .product();
```

The call blocks until the answer comes. A load the screen need not wait for runs off the turn of the actions, in a `Delivery` ([presentation-guide.md](presentation-guide.md)). There is no global runner: each application is given its own when it is made.

### The two runners

| | `LocalActionRunner` | `HttpActionRunner` |
|---|---|---|
| Module | `framework-api-server` | `framework-api` (TeaVM-safe) |
| Where | the presenters run on the server: remote views, Vaadin, SWT | the presenters run elsewhere: teavm.web, any HTTP client |
| Path | `ApiInvoker` in the same process | `SessionTransport` → HTTP → `ApiDispatcher` → `ApiInvoker` |
| The user | resolved from the session's token at each call | resolved by the server from `Authorization: Bearer` |
| An expired token | renewed once through the session, the call made again | the same |

`LocalActionRunner` writes the request through the contract on every call, so a request the network would refuse (a required value missing) is refused in the process too. With `throughCodecs` set to `true`, the action and the answer also go through the codecs, as over REST; tests use it.

The Store's server-side presenters get theirs from `StoreApiImpls.actions(session, clientAddress, locale, clock)`: each action runs at the application's clock, so the presentation and its actions agree on "now" ([ADR 0128](../../../docs/adr/0128-the-actions-a-presentation-runs-in-its-process-run-at-its-clock.md)). teavm.web makes an `HttpActionRunner` over the browser's transport:

```java
new HttpActionRunner(new FetchApiTransport(apiBaseUrl + "/api"), session, locale)
```

### What the REST transport sends

`SessionTransport` adds the credentials and headers to every call:

| Header | When | Value |
|---|---|---|
| `Authorization: Bearer <token>` | an action that is not public | the session's access token |
| `X-Client-Id` | every call | a random id made once per application instance (or browser tab) |
| `X-Request-Id` | every write | a new random id per call; the same one when the call is sent again after a renewal |
| `Accept-Language`, `X-Time-Zone` | every call, when the application knows them | from the application's `clientLocale()` |
| `Prefer: respond-async` | an action that reports, run with a sink | section 8 |

A call refused with `401 api.SESSION_EXPIRED` is renewed once through the session (`ApiSession.renew`) and sent again. If the session cannot be renewed, the caller gets `api.SESSION_EXPIRED`.

### Writes run in one transaction

The method says what the action guarantees. A `GET` reads, with no transaction of its own. A `POST`, `PUT`, `PATCH` or `DELETE` runs its implementation inside one transaction of the module, opened by the `ApiInvoker`, in the process or behind the dispatcher. A failure rolls it back.

No transaction crosses the network. A write that takes several rows is one action: a purchase and all its lines are one `PurchaseCreate`.

An implementation that must keep its own transactions is registered with `registerOwnTransactions`, and the invoker opens none around it. The framework's sign-in actions do this: a sign-in refused for a wrong password still counts the failure and spends the nonce, which a transaction around it would take back. The registration says it, because whether a write runs in a transaction is a fact of the action, known before its implementation is made.

```java
registry.registerOwnTransactions(SignIn.CONTRACT, context -> new SignInImpl(addressLimit, context));
```

Every implementation is made before any transaction opens: a constructor reads nothing, and one that refuses the call refuses it with no transaction open.

**Rules**

- Run actions with `this.app.actions().run(action)`; read the `Outcome`'s components.
- Do not block a navigation on a slow call: use a `Delivery`.
- Pick the method by what the action does: `GET` reads, the others write.
- Make a write that takes several rows one action.
- Use `registerOwnTransactions` only when a failure must leave records behind.
- Write each implementation as a class of its own, never a lambda.

## 7. A write sent again

This section shows how the server carries a write out once, however many times it arrives over REST.

An HTTP client may send a call again by itself, for example when a reused connection drops before the answer. The server may have carried the first one out. So `ApiDispatcher` keeps the answer of each write that succeeded and gives it back to a copy of the same call ([ADR 0061](../../../docs/adr/0061-a-failure-says-only-what-the-action-declares-and-a-write-that-gives-credentials-keeps-no-answer.md)).

### What makes a copy

A copy has the same owner, the same `X-Request-Id` and the same call:

| Caller | Owner of the kept answer | Call |
|---|---|---|
| signed in, with `X-Client-Id` | `user:<id>/client:<X-Client-Id>` | method, path and query |
| signed in, without `X-Client-Id` | `user:<id>` | method, path and query |
| no user, with `X-Client-Id` | `client:<X-Client-Id>` | method, path, query **and the SHA-256 of the body** |
| no user, no `X-Client-Id` | none: the write runs every time | — |

The address is never the owner: clients behind one proxy share it. Both ids are at most 64 characters (`Api.CLIENT_ID_MAX_LENGTH`); a longer one is `api.INVALID_INPUT`.

### What a copy gets

- The first call succeeded: the copy gets the same answer, and the write is not carried out again. Answers are kept for two minutes, in the memory of the instance.
- The first call is still running: the copy waits for it, up to 30 seconds. Past that it gets `409 api.IN_PROGRESS`. Sent again later, it gets the first one's answer.
- The first call failed: nothing was kept (its transaction rolled back), so the copy is carried out.

```http
POST /api/purchases
Authorization: Bearer eyJhbGciOi...
X-Client-Id: 5d1c7a52-7c1e-4a8e-9f0b-2f3c6c1d9e41
X-Request-Id: 0b9e3c4f-1a2d-4f6e-8c7b-9d0a1e2f3a4b
Content-Type: application/json

{"checkoutId":"c-81f2","lines":[{"productId":3,"quantity":2}]}

HTTP/1.1 200 OK
Content-Type: application/json
Server-Timing: action;dur=18.204, total;dur=19.110

42
```

The same request with the same three headers answers `42` again, without a second purchase.

The kept answers live in the dispatcher only. A `LocalActionRunner` calls the invoker directly: a presenter in the process does not send the same call twice.

### Credentials keep no answer

A write that gives credentials declares `keepNoAnswer()`. A copy runs again every time, and the write's own one-time checks decide. The framework's `SignIn`, `SessionResume` and `SessionRenew` do this:

```java
markPublic();
// it gives credentials: a copy is carried out again, and the nonce the first one spent refuses it
keepNoAnswer();
```

### A write made once per business key

`X-Request-Id` covers a call the transport sends again. It does not cover a user who clicks Buy again after the answer was lost. For that the action itself names the attempt. `PurchaseCreate` carries a `checkoutId` the cart keeps until it changes, and the server answers the purchase that checkout already made ([ADR 0052](../../../docs/adr/0052-a-purchase-is-made-once-per-checkout.md)).

**Rules**

- Over REST, send `X-Client-Id` on every call and a new `X-Request-Id` on every write; `SessionTransport` does both.
- Mark a write that answers credentials with `keepNoAnswer()`.
- When the same write must not happen twice whatever the transport does, give the action an id of its own and make the server answer the first result for it.

## 8. An action that reports its progress

This section shows how a long action tells its caller how far it got, in the process and over REST.

A long action can report while it runs ([ADR 0116](../../../docs/adr/0116-a-long-action-reports-how-far-it-got-to-its-caller.md)). The Store's `ProductImageUpdate` reports the step it reached.

### The action declares it

The action implements `ApiAction.Reporting<Outcome, P>`, where `P` is what it reports, and its contract declares it with `reports(codec, type, doc)`:

```java
public final class ProductImageUpdate
        implements ApiAction.Reporting<ProductImageUpdate.Outcome, ProductImageUpdate.Step> {

    @Schema(description = "The step the server reached")
    public enum Step {
        CHECKING,
        SAVING;

        public static final JsonCodec<Step> CODEC = Codecs.enumOf(Step::valueOf);
    }

    public static final class Contract extends ActionContract<ProductImageUpdate, Void, Outcome> {

        private Contract() {
            super(HttpMethod.PUT, "/products/{productId}/image", "product",
                    "Replaces the image of a product (roles ADMIN or MANAGER)", ActionAnswer.none(),
                    Api.Error.FORBIDDEN, ProductStructs.Error.NOT_FOUND, ProductStructs.Error.INVALID_IMAGE);
            reports(Step.CODEC, Step.class, "The step the server reached");
        }
        // write, read and outcome
    }
}
```

`requireExactly` refuses one without the other.

### The implementation reports

`context.progress(action)` gives a `ProgressSink<P>`: `report(value)`, and `wanted()`, which turns `false` once the caller no longer wants the answer.

```java
var progress = this.context.progress(action);
progress.report(ProductImageUpdate.Step.CHECKING);
if (!isValid(action.image())) {
    throw new ApiException(ProductStructs.Error.INVALID_IMAGE);
}
progress.report(ProductImageUpdate.Step.SAVING);
```

With nobody listening, the sink drops every report. Stopping is the implementation's choice: a long loop checks `wanted()` and throws, which rolls a write's transaction back.

### The caller hands its sink

`ActionRunner.run(action, progress)` runs the action and hands its reports to `progress`. A presenter passes the `Progress` of its reporting `Delivery`, mapped to what the screen shows. From `ProductPresenter`:

```java
var update = new ProductImageUpdate()
        .withProductId(productId)
        .withImage(image);
// the server's steps come as the presenter's own
actions.run(update, progress.from(ProductPresenter::messageOf));
```

Each report then reaches the presenter in a turn of its own, guarded like the delivery's answer ([presentation-guide.md](presentation-guide.md)). `run(action)` without a sink runs it as any action; its reports go nowhere.

### In the process and over REST

| | `LocalActionRunner` | `HttpActionRunner` |
|---|---|---|
| Reports | handed to the sink as the implementation gives them, in its thread | the last report, seen 50 ms after the start, then every 250 ms (`POLL_INTERVAL`; `pollingEvery(interval)` for another) |
| Reports between two looks | none lost | merged: only the newest is seen |
| Stopping | `wanted()` is the sink's | sends `DELETE /tasks/<id>`, then throws `CancellationException`; it sends the `DELETE` too on any exit without the answer |
| A sink nobody listens to (`listens()` false) | runs the action | asks for no task: the action answers when it is done |

Over REST the runner asks for a **task**. The request carries `Prefer: respond-async` (RFC 7240), and the server answers at once:

```http
PUT /api/products/3/image
Authorization: Bearer eyJhbGciOi...
X-Client-Id: 5d1c7a52-7c1e-4a8e-9f0b-2f3c6c1d9e41
X-Request-Id: 7f3a9e10-2b4c-4d6e-9a8b-1c2d3e4f5a6b
Prefer: respond-async
Content-Type: application/json

{"image":"iVBORw0KGgo..."}

HTTP/1.1 202 Accepted
Location: /api/tasks/9c1e2d3f-4a5b-4c6d-8e7f-0a1b2c3d4e5f
Preference-Applied: respond-async
Content-Type: application/json

{"task":"9c1e2d3f-4a5b-4c6d-8e7f-0a1b2c3d4e5f","progress":null}
```

The client follows the task until it is done:

```http
GET /api/tasks/9c1e2d3f-4a5b-4c6d-8e7f-0a1b2c3d4e5f
Authorization: Bearer eyJhbGciOi...
X-Client-Id: 5d1c7a52-7c1e-4a8e-9f0b-2f3c6c1d9e41

HTTP/1.1 202 Accepted
Content-Type: application/json

{"task":"9c1e2d3f-4a5b-4c6d-8e7f-0a1b2c3d4e5f","progress":"SAVING"}

GET /api/tasks/9c1e2d3f-4a5b-4c6d-8e7f-0a1b2c3d4e5f
...

HTTP/1.1 204 No Content
Server-Timing: action;dur=41.870, total;dur=0.412
```

Once done, the task answers what the request would have answered without the preference: here `204`, since `ProductImageUpdate` answers none. A failure is its status and `ApiErrorBody`.

### Who owns a task

| Rule | Value |
|---|---|
| Owner | the owner of a write's kept answer (section 7): the user and the client id, or the client id alone |
| No owner (no user, no `X-Client-Id`) | no task: the action answers when it is done |
| Another owner, or a task no longer kept | `404 api.NOT_FOUND` |
| A token that no longer holds | `401 api.SESSION_EXPIRED`, so the client renews and asks again |
| Answer kept after it is done | 2 minutes (`ApiTasks.KEPT`) |
| Tasks per user | 4 kept, whatever client ids it gives (`ApiTasks.KEPT_PER_USER`): one running, or done with its answer not yet read and still kept (one past its 2 minutes counts for no one, swept or not); one more is `429` with `Retry-After: 1` |
| A public action's task | its client's, whatever token follows it |
| Tasks in all | 10,000 (`ApiTasks.MAX_TASKS`); when full, the tasks read or past their time are dropped first, and one more is `429` only when none is left |
| Once closed | a new task is `503 api.UNAVAILABLE`; one running is no longer wanted, and the close waits for them up to 5 s |
| `DELETE /tasks/<id>` | `204`; the implementation's `wanted()` turns `false`; a task already done is dropped |

The runner follows the task where the `Location` header says, from where the tasks' route begins (a server under a context answers `/shop/api/tasks/<id>`, and the runner asks for `/tasks/<id>` through its transport, which holds the rest), or else under `/tasks/<id>`. A look refused with `429` or `503` is asked again after its `Retry-After` (at most 30 s), five times in a row at most.

Tasks live in the memory of the instance that runs them. An API client stays on one instance, as for its kept answers, and a task does not survive its instance.

### Wiring the tasks

The server makes an `ApiTasks` over its scheduler, hands it to the dispatcher and closes it on clean-up. From the Store's backend (`BusinessContext`):

```java
this.apiRegistry = StoreApiImpls.start(cleanUp);
// an action that reports runs as a task, on the server's scheduler, for a client that prefers one
var tasks = new ApiTasks(this.scheduler);
cleanUp.push(tasks::close);
this.apiDispatcher = new ApiDispatcher(apiRegistry, tasks);
```

A dispatcher made without `ApiTasks` answers every action when it is done, whatever the request prefers.

**Rules**

- An action that reports implements `ApiAction.Reporting<Outcome, P>` and declares `reports(codec, type, doc)`.
- The implementation reports through `context.progress(action)` and checks `wanted()` in long loops.
- A presenter passes its delivery's `Progress` to `run(action, progress)`, mapped with `from(...)`.
- The server gives the dispatcher an `ApiTasks` on its scheduler, closed on clean-up.

## 9. The OpenAPI document

This section shows where the REST API's description comes from and how it is kept in step with the code.

The OpenAPI document is generated from the contracts by `OpenApiWriter` (`framework-api-server`). It reads each contract's method, route, subject (the tag), summary, `describe(...)` text, parameters with their docs and bounds, body, answer and errors. An action that reports also gets the `Prefer` header, a `202` with its task's schema (`ProductImageUpdateTask`), and the path `/tasks/{task}`.

The schemas of bodies and answers come from the `@Schema` annotations (`io.swagger.v3.oas.annotations.media.Schema`) on the records and their components:

```java
@Schema(description = "A product as a screen shows it")
@JsonRecord
public record ProductItem(
        @Schema(description = "The product's id") Long id,
        @Schema(description = "The product's name") String name,
        @Schema(description = "What one unit costs now, in US dollars") Double price,
        @JsonField(omitNull = true)
        @Schema(description = "The product's description; absent in a list, and when it has none")
        String description) {
```

Every failure goes as its status with `ApiErrorBody`. Each status lists the codes that answer with it, the action's own first. A component's `@JsonField` shows there too: `required` lists it as required, `nullable` marks it nullable. A public action's operation declares `security: []` (no token); the others take `Authorization: Bearer`. The task routes are the operations `TaskFollow` and `TaskStop`, and each action that reports has a schema `<Action>Task`.

In the Store:

- `docs/openapi.json` is committed. `StoreCodegen openapi` (`store.scripts`, through `GenerateOpenApi` of `framework-codegen`) writes it from `StoreApi.ALL`. Run from `fontes/`:

  ```bash
  mvn exec:java -pl br.com.wdc.store/br.com.wdc.store.scripts \
      -Dexec.mainClass="br.com.wdc.store.scripts.codegen.StoreCodegen" -Dexec.args="openapi"
  ```

- `OpenApiSpecTest` fails while the committed document differs from what the code describes. A change to the API shows there as a diff, accepted by generating the document again.
- The backend serves the same document at `/openapi.json` (`JavalinApiRoutes.document`), and `work/deployment/openapi` shows it in Swagger UI.

**Rules**

- Put `@Schema` with a description on every record that travels and on each of its components.
- Give every parameter and body a doc, and every number its bounds.
- After changing an action, generate the document again and review the diff.

## 10. Testing an action both ways

This section tells you how to prove an action works the same in the process and over REST.

An action runs two ways, so test it both ways. The framework's own `ApiRoundTripTest` runs the same sample actions through three runners and expects the same answers:

```java
private ActionRunner rest(ApiSession session) {
    return new HttpActionRunner(new SessionTransport(new InMemoryTransport(), session, "client-1"));
}

private ActionRunner local(ApiSession session) {
    return new LocalActionRunner(registry.invoker(), session);
}

private ActionRunner throughCodecs(ApiSession session) {
    return new LocalActionRunner(registry.invoker(), session, true);
}
```

`InMemoryTransport` is an `ApiTransport` that hands each request to an `ApiDispatcher` in memory, so the REST path runs without a web server.

The Store's `TestEnvironment` runs in `LOCAL` mode (the actions in the process) and `REST` mode (over HTTP to a started server). Its tests sign in real users and assert both what a user reaches and what is refused: in `StoreActionTest` another user's receipt is `purchase.NOT_FOUND`; in `ProductPriceUpdateTest` and `ProductPriceUpdateRestTest` a customer's price change is `api.FORBIDDEN`.

[testing-guide.md](testing-guide.md) covers this layer in full, with the presenter tests above it.

**Rules**

- Run each action in the process (with `throughCodecs`) and over REST.
- Test what each role reaches and what it is refused.
- Test each declared error, and that an undeclared failure comes out as `api.INTERNAL`.

---

## See also

- [framework-api](../br.com.wdc.framework.api/README.md) and [framework-api-server](../br.com.wdc.framework.api.server/README.md): the types of each module.
- [security-guide.md](security-guide.md): sign-in, sessions and authorization.
- [The data layer](../../../docs/data-layer.md#actions--what-the-presenters-ask-of-the-server): actions in the Store's architecture.
- ADRs: [0041](../../../docs/adr/0041-presenters-reach-the-server-through-actions.md), [0048](../../../docs/adr/0048-an-action-holds-its-own-structures.md), [0049](../../../docs/adr/0049-an-action-answers-its-outcome.md), [0050](../../../docs/adr/0050-an-action-for-some-roles-declares-and-checks-them.md), [0060](../../../docs/adr/0060-an-action-declares-its-contract-and-the-application-runs-it.md), [0061](../../../docs/adr/0061-a-failure-says-only-what-the-action-declares-and-a-write-that-gives-credentials-keeps-no-answer.md), [0065](../../../docs/adr/0065-the-api-refuses-what-it-documents-and-keeps-its-secret-in-a-file-of-its-own.md), [0101](../../../docs/adr/0101-the-client-tells-its-language-and-time-zone-and-the-application-has-a-clock.md), [0116](../../../docs/adr/0116-a-long-action-reports-how-far-it-got-to-its-caller.md), [0119](../../../docs/adr/0119-an-action-lists-its-members-from-what-it-is-to-how-it-travels.md), [0120](../../../docs/adr/0120-an-implementations-shared-code-has-one-role-per-class-grouped-by-a-prefix.md), [0125](../../../docs/adr/0125-a-lists-order-is-typed-terms-from-the-address-to-the-criteria.md), [0128](../../../docs/adr/0128-the-actions-a-presentation-runs-in-its-process-run-at-its-clock.md), [0134](../../../docs/adr/0134-a-records-codec-is-generated-from-its-components.md), [0137](../../../docs/adr/0137-an-implementation-is-made-for-each-call.md).
