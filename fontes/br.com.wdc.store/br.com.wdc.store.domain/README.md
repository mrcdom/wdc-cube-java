# br.com.wdc.store.domain

The **pure domain** module of the WDC Store application. It defines the entities, repository contracts, query criteria, the roles and the configuration holders — with no dependency on persistence or presentation frameworks. It is a server-only module: the presenters reach it through the actions (`br.com.wdc.store.api`), whose implementations (`br.com.wdc.store.api.impl`) are its consumers.

The generic abstractions it builds on live in `br.com.wdc.framework.domain` (`framework-domain`): `Repository`, `Page`, `Criteria`/`Criterion`, `Projection*`, the base exceptions (`BusinessException`, `AccessDeniedException`, `OfflineException`, ...), `AppConfig`, `TransactionService` and the security contracts (`SecurityContext`, `AuthenticationService`).

## Structure

The module is organized **by entity**: each entity package holds the three classes of that entity.

```mermaid
graph TD
    root["domain/"]
    root --> StoreConfig["StoreConfig.java<br/><small>Work directory, AppConfig, its folders, JWT secret</small>"]
    root --> StoreTx["StoreTransactions.java<br/><small>BEAN holder of the module's TransactionService</small>"]

    root --> product["product/"]
    product --> Product["Product"]
    product --> ProductCrit["ProductCriteria"]
    product --> ProductRepo["ProductRepository"]

    root --> user["user/"]
    user --> User["User"]
    user --> UserCrit["UserCriteria"]
    user --> UserRepo["UserRepository"]

    root --> purchase["purchase/"]
    purchase --> Purchase["Purchase"]
    purchase --> PurchaseCrit["PurchaseCriteria"]
    purchase --> PurchaseRepo["PurchaseRepository"]

    root --> purchaseitem["purchaseitem/"]
    purchaseitem --> PurchaseItem["PurchaseItem"]
    purchaseitem --> PurchaseItemCrit["PurchaseItemCriteria"]
    purchaseitem --> PurchaseItemRepo["PurchaseItemRepository"]

    root --> security["security/"]
    security --> Role["Role (ADMIN, CUSTOMER, MANAGER)"]
```

A new entity gets its own package with the complete set (`Xxx`, `XxxCriteria`, `XxxRepository`). Entities and criteria stay on the server, so they have no codec: an action's request and answer are records with their own `JsonCodec` ([ADR 0109](../../../docs/adr/0109-entities-and-criteria-have-no-codec.md)).

## Principles

- **No infrastructure dependencies** — only the framework (`framework-commons`, `framework-domain`) and Commons IO
- **Fluent entities** — each entity implements `KeyedEntity`, with `private` fields, a `field()` accessor and a `withField(...)` setter that returns `this`; no persistence annotations
- **Repositories as interfaces** — registered via `AtomicReference<XxxRepository> BEAN` (lightweight Service Locator)
- **Typed criteria** — each entity has its own `XxxCriteria`, whose fields are `Criterion` objects, plus projection and a closed set of orderings
- **Roles, not permissions** — the `Role` enum lists the roles; what a user may do is decided by each action's implementation

## Entities

| Entity | Fields |
|--------|--------|
| `User` | `id`, `userName`, `password`, `name`, `roles` (comma-separated string) |
| `Product` | `id`, `name`, `price`, `description`, `image` |
| `Purchase` | `id`, `buyDate`, `user`, `items` |
| `PurchaseItem` | `id`, `amount`, `price`, `purchase`, `product` |

Entities are built by chaining setters, relations included:

```java
var item = new PurchaseItem()
        .withAmount(2)
        .withPrice(product.price())
        .withPurchase(new Purchase()
                .withId(purchaseId))
        .withProduct(product);
```

## Repositories

Each repository extends the generic `Repository<E, C, K>` from `framework.domain.repository`:

```java
public interface ProductRepository extends Repository<Product, ProductCriteria, Long> {
    AtomicReference<ProductRepository> BEAN = new AtomicReference<>();
    // newProjection() and fetchById(...) as default methods, plus entity-specific operations
}
```

The generic contract:

| Method | Notes |
|--------|-------|
| `boolean insert(E bean)` | |
| `boolean update(E newBean, E oldBean, E projection)` | Overloads `update(newBean)` and `update(newBean, oldBean)`. Writes the fields marked in the projection; without one, the fields that differ from `oldBean`; without either, the fields of `newBean` with a value — clearing a column takes marking it in a projection |
| `boolean insertOrUpdate(E newBean, E oldBean)` | Inserts when `oldBean` is `null` |
| `int delete(C criteria)` | |
| `int count(C criteria)` | |
| `List<E> fetch(C criteria, int offset, int limit)` | Overloads `fetch(criteria)` and `fetch(criteria, limit)` |
| `Counted<E> fetchAndCount(C criteria, int offset, int limit)` | Default: `fetch` + `count`; over a `JsonQuery`, one statement |
| `Page<E> fetchPage(C criteria, int page, int pageSize)` | Default: over `fetchAndCount`; past the last page, the last (with no row, the first) |
| `E fetchById(K id, E projection)` | Default in each entity repository: a criteria with equality on the key |
| `E newProjection()` | Projection with all the entity's shallow fields |

`ProductRepository` adds `fetchImage(Long)`, `fetchImage(Long, Integer)` (scaled to that many pixels on its longer side, kept beside the original) and `updateImage(Long, byte[])` (`null` clears it). The image is also a field of `Product`, written by `insert`/`update` and read when a projection asks for it; an empty image is no image. The concrete implementation (jOOQ, in `persistence.impl`) is placed in the `BEAN` when the server starts.

## Criteria

Each field of an `XxxCriteria` is a `Criterion` created with the criteria:

- `Criterion` — `eq`, `ne`, `in`, `isNull`, `isNotNull`
- `ComparableCriterion` — adds `gt`, `ge`, `lt`, `le`, `between`
- `TextCriterion` — adds `like`, `ilike`, `containing`, `startingWith`; folded, ignoring accents and case: `flike`, `containingFolded`, `startingWithFolded`, `matchingWords` (`Words` of `framework-commons`, ADR 0129)

Requests on a field accumulate with `AND`; `or()` makes the field disjunctive. A disjunction across fields goes in alternative groups, `withAnyOf(group, ...)`: each group is a criteria of the same entity, and at least one must match besides the outer fields. The groups are server-side only: criteria do not travel. A field is **never `null`** — test it with `hasXxx()`. A fluent declaration sets every field by its `withXxx`: `withXxx(value)` is a shortcut for equality, and `null` does not filter; `withXxx(condition)` takes any other, one per call (`Criteria.with(this, field, condition)`; ADR 0136).

```java
var criteria = new ProductCriteria()
        .withProjection(projection)
        .withName(name -> name.containing("phone"))
        .withPrice(price -> price.between(10.0, 100.0))
        .withOrderBy(ProductCriteria.OrderBy.NAME_A_TO_Z);

var page = ProductRepository.BEAN.get().fetch(criteria, 0, 20);
```

`OrderBy` is a per-entity enum of complete orderings (e.g. `OLDEST_FIRST`, `NEWEST_FIRST`, `CHEAPEST_FIRST`); offset and limit are arguments of `fetch`.

## Projection

A projection is an entity instance whose non-null fields mark the columns to load. `ProjectionValues` (framework) provides sentinel values for each type, read by a static import of its short name, `PV` (`new Product().withId(PV.i64).withName(PV.str)`); each repository's `newProjection()` returns the projection of all shallow fields.

## Configuration and transactions

Every host (backend, Vaadin, SWT) starts from an explicit work directory: `StoreConfig.resolveWorkDir(args, env)` takes it from `--workdir=<folder>` or `STORE_WORKDIR`, and refuses to start without one or with a folder that does not exist. `StoreConfig.Internals.load(workDir)` loads `config/application.toml` with the framework's `AppConfig` and points the fixed subfolders (`config/`, `data/`, `log/`, `tmp/`, `deployment/`) at it, along with the JWT secret and the limit of the sign-in actions (`/api/auth`). Code refers to the folders through `StoreConfig`, never to a fixed path.

`StoreTransactions.BEAN` holds the module's `TransactionService`, populated by the composition root.

## Security (RBAC)

`Role` is the list of roles (ADMIN, CUSTOMER, MANAGER). `Role.parse(...)` reads the user's `roles` column, ignoring unknown names, and `Role.names(...)` is what the security context carries. A role has no permissions of its own: what a user may do is decided by each action's implementation, for its one use ([docs/security-architecture.md](../../../docs/security-architecture.md#authorization-per-action)).

The authentication and context contracts (`AuthenticationService`; `SecurityContext`, the user of a call, which the server resolves from the access token and hands to the implementation; `AccessDeniedException`) are in `br.com.wdc.framework.domain`; the SCRAM computation, `PasswordUtil` and `PasswordVerifiers` are in `framework-api`.

## Dependencies

- `framework-commons` — serialization (`KeyedEntity`, `ExtensibleObjectOutput`/`Input`), logging
- `framework-domain` — generic domain abstractions
- Commons IO — I/O utilities
