# Data Layer — Domain, Persistence and REST API

[Context](#context)  
[The Problem This Architecture Solves](#the-problem-this-architecture-solves)  
[Module Overview](#module-overview)  
[The Domain Module — The Contract](#the-domain-module--the-contract)  
[Repositories as Injectable Interfaces](#repositories-as-injectable-interfaces)  
[Criteria — Queries without SQL Strings](#criteria--queries-without-sql-strings)  
[Selective Projection — Load Only What You Need](#selective-projection--load-only-what-you-need)  
[The Persistence Module — The Implementation](#the-persistence-module--the-implementation)  
[JsonQuery — Declarative Bean↔Table Mapping](#jsonquery--declarative-beantable-mapping)  
[Lazy Relations — Subqueries without N+1](#lazy-relations--subqueries-without-n1)  
[RBAC Security — Roles, and Authorization per Action](#rbac-security--roles-and-authorization-per-action)  
[Actions — What the Presenters Ask of the Server](#actions--what-the-presenters-ask-of-the-server)  
[Complete Flow — From the View to the Database](#complete-flow--from-the-view-to-the-database)  
[Transactions — Atomicity and Dual JTA/JDBC Mode](#transactions--atomicity-and-dual-jtajdbc-mode)  
[Conclusions](#conclusions)  

---

## Context

Every system that deals with data faces the same dilemma: where does the SQL go? How do you isolate the domain from the database technology? What do you do when part of the views runs on the server and another part runs on the client (browser, mobile)?

This document describes how the WDC Store project solves these problems with a sharp separation of responsibilities: a domain and a persistence that belong to the server alone, and a small contract of **actions** — the things the screens ask of the server — that **the same presenter code calls in the server's process or over HTTP**, without any modification ([ADR 0041](adr/0041-presenters-reach-the-server-through-actions.md)).

---

## The Problem This Architecture Solves

Imagine you have five frontend implementations for the same system. Some run their presenters on the server (Vaadin, SWT, remote mode). Others run them on the client (TeaVM compiled to JavaScript) and must reach the data over HTTP.

The natural question is: how does the business code — Presenters, rules — stay **identical** in both cases?

The answer lies in the contract: the presenters never touch the data themselves. Each thing they ask of the server is an action — show a product, record a purchase, sign in — a class with its request and its contract, which the application's runner runs (`app.actions().run(action)`). On the server, the action runs its implementation in the same process; anywhere else, it is one REST call to the server, which runs the same implementation and writes its time in `Server-Timing`, with any header the implementation set (`context.header(name, value)`). Whoever calls the action does not know which of the two happens.

```mermaid
graph TD
    subgraph Consumers["Consumers (identical)"]
        P["Presenters → actions<br/>(ProductQuery, PurchaseCreate, ...)"]
    end

    subgraph Contract["Contract (store.api)"]
        RUN["the application's ActionRunner<br/>(ProductQuery.CONTRACT)"]
    end

    subgraph Server["Server (store.api.impl → persistence)"]
        IMPL["ProductQueryImpl<br/>→ ProductRepository → jOOQ"]
    end

    P --> RUN
    RUN -->|"presenters on the server:<br/>LocalActionRunner"| IMPL
    RUN -->|"presenters in the browser:<br/>HttpActionRunner → GET /api/products/{productId}"| IMPL
```

The repositories are the server's own: only the implementations of the actions and the server's services reach them. What crosses the network is the list of actions the screens use, each with its own rule, not every query a repository can answer.

---

## Module Overview

```mermaid
graph LR
    domain["store.domain<br/><small>Models, criteria, repository contracts, roles</small>"]
    persistence["store.persistence.impl<br/><small>jOOQ + H2/PostgreSQL + JsonQuery</small>"]
    api["store.api<br/><small>The actions: contract, records, codecs</small>"]
    impl["store.api.impl<br/><small>One implementation per action</small>"]

    domain --> persistence
    domain --> impl
    api --> impl
```

| Module | External dependencies | Responsibility |
|--------|-----------------------|-----------------|
| `domain` | framework.commons, framework.domain, Commons IO | Models, interfaces, criteria, roles |
| `persistence.impl` | jOOQ, Gson, jsoup, framework.jooq, framework.auth (the H2 and PostgreSQL drivers optional) | SQL implementation of the repositories |
| `api` | framework.api (swagger annotations) | The actions the presenters call: requests, answers, codecs, errors; compiles to TeaVM |
| `api.impl` | framework.api.server, domain | Runs each action on the server: who may take it, what it reaches |

The presentation depends on `api` alone; `domain`, `persistence.impl` and `api.impl` are server-only modules, which teavm.web does not compile.


## The Domain Module — The Contract

The `domain` module is **purely conceptual**. It knows nothing about databases, HTTP, or any persistence framework. It only defines what exists in the system.

### Criterion: one field, several requests

Each filterable field of an `XxxCriteria` is a `Criterion`, and the field's type decides what can be requested of it:

| Class | Adds | For |
|---|---|---|
| `Criterion` | `eq` `ne` `in` `isNull` `isNotNull` | what is compared only by identity — enum, boolean, foreign key |
| `ComparableCriterion` | `gt` `ge` `lt` `le` `between` | number, date, timestamp |
| `TextCriterion` | `like` `ilike` `containing` `startingWith`, folded: `flike` `containingFolded` `startingWithFolded`, and `matchingWords` | text |

```java
new ProductCriteria()
        .withProductId(productId -> productId.in(1L, 2L, 3L));

new UserCriteria()
        .withUserName(userName -> userName.startingWith("adm"));
```

**Every field of a fluent declaration is set by its `withXxx`** ([ADR 0136](adr/0136-every-field-of-a-criteria-is-set-by-its-with.md)). Beside its value's shortcut, `withXxx(value)`, each field has a `withXxx(condition)` that runs a condition on the field and answers the criteria, one condition per call; its body is `Criteria.with(this, field, condition)`. A test with no value reads as a method reference, `withNote(Criterion::isNull)`. The getters stay, for the repositories to read the fields.

This rules out, at compile time, a `between` on a field with no useful ordering: whoever declares the field knows the column type and picks the class.

**`containing` and `startingWith` take the text literally**: a `%` or `_` in it is searched for, not taken as a wildcard (`TextCriterion.escape`; the translation declares the escape, `ESCAPE '\'`). `like` and `ilike` take a pattern, wildcards included; one that ends in an escape left alone, which escapes nothing, is refused (400) — PostgreSQL would fail on it and H2 match nothing.

**A folded request ignores accents and case** on both sides: `containingFolded("sao")` finds "São Paulo" and "SAO". The rule is `Words.fold` of `framework-commons`, one rule for the database, the actions and the presentations ([ADR 0129](adr/0129-the-folding-of-text-is-one-rule-for-the-database-the-actions-and-the-presentations.md)) (decomposed, marks removed, ß → ss, æ → ae, ø → o, ł → l and a few more, lower case); where the JVM's `Normalizer` is, a JVM host installs it, `Words.useDecomposer(NormalizerDecomposer.INSTANCE)` (the backend, Vaadin, SWT), and elsewhere, in TeaVM, a table generated from it gives the same text), and the database runs the same one, `wdc_fold`, which a migration step makes (`FoldedText.migration(dsl)`: SQL on PostgreSQL, an alias to the Java rule on H2). On PostgreSQL, `FoldedText.foldIndex(dsl, index, table, column)` makes a trigram index over `wdc_fold(column)`, which a `LIKE '%…%'` uses. `matchingWords("sao paul")` asks every word at the start of a word of the column, through `wdc_words` (with `FoldedText.wordsIndex` on PostgreSQL); a run of `Words.MAX_WORD` (512) characters or more (a hash, a base64) is no word, on every database and in the presentations alike, so a text made only of such runs finds nothing ([ADR 0142](adr/0142-a-value-is-written-as-the-database-keeps-it-and-read-back-as-it-was.md)). The database's functions are written by the JVM that runs the migration: a later rule is brought to it by a new migration step that writes them again (`FoldedText.functionsDdl()`) and rebuilds the indexes.

**Successive requests accumulate, and by default they hold together (`AND`).** That is what makes `ge(start)` followed by `le(end)` — as they come from two screen fields — mean a range, and `ne(1)` with `ne(2)` exclude both. Were `OR` the default, these cases would return almost the whole table with nothing pointing to the error. An alternative is requested with `or()`, and the disjunction applies **within** the field; across fields it is always `AND`:

```java
new UserCriteria()
        .withUserName(userName -> userName.or().eq("admin"))
        .withUserName(userName -> userName.eq("jdoe"));   // (userName = 'admin' OR userName = 'jdoe')
```

`or()` and `and()` answer the criterion's own class, so the condition goes on with its operators; an application's subclass of `Criterion` overrides both with its own return type, as `ComparableCriterion` and `TextCriterion` do.

On the server, a disjunction **across** fields goes in **alternative groups**: each group is a criteria of the same entity, its fields in `AND`, and the criteria requires its own fields and at least one group. A group may have groups of its own; a group with no field matches every row.

```java
new UserCriteria()
        .withAnyOf(
                new UserCriteria()
                        .withUserName("admin"),
                new UserCriteria()
                        .withName(name -> name.containing("Roe")));   // userName = 'admin' OR name LIKE '%Roe%'
```

Each entity's `ApplyConditions` translates the groups with the same `apply`, through `CriterionTranslator.anyOf`; server code uses them to restrict rows by several scopes. **They are for server code**: criteria do not travel, so no client can send any tree of `OR`s over any columns. A search of one term in several columns is a criteria field of its own, which the repository translates with `CriterionTranslator.translateAny(columns, criterion)` — a provisioned disjunction, like the orderings ([Securing an Application → Criteria](../fontes/br.com.wdc.framework/docs/security-guide.md#4-criteria-alternative-groups-and-searches)).

**A null value adds no request**, instead of erasing the previous ones — this preserves the habit of building a filter from a screen, where empty means "do not filter by this". To erase, `clear()`; to compare against null, `isNull()`. The `withXxx(value)` shortcuts are `withXxx(xxx -> xxx.eq(value))`.

**An empty set in `in` matches no row**: a search finds nothing, a count is 0 and a delete deletes nothing. A list of ids that came out empty (no item selected, nothing left to process) is a filter by none, never a filter by all; only `null` leaves the field out. Read the other way round, `delete(new ProductCriteria().withProductId(productId -> productId.in(selected)))` with nothing selected would wipe the table.

The translation to jOOQ is written **once**, in `CriterionTranslator`. What remains for each entity is to say which column corresponds to each field and, when the domain type differs from the column type, how to convert the value:

```java
return CriterionTranslator.and(Arrays.asList(
        CriterionTranslator.translate(enProduct.ID, criteria.productId()),
        CriterionTranslator.translate(enProduct.NAME, criteria.name()),
        // The column is NUMERIC and the domain speaks Double: the conversion belongs to the field,
        // and applies equally to eq, between and in.
        CriterionTranslator.translate(enProduct.PRICE, criteria.price(), BigDecimal::valueOf)));
```

A field that is not a column of the table — `PurchaseCriteria.productId`, which lives in the items — comes out as `EXISTS`, but the inner condition also comes from the translator, so `in`, `between` and the disjunction work there the same way.

> **Careful:** `criteria.productId()` is never `null` — the field always exists, whether set or not. Testing `criteria.productId() == null` compiles and is always false. What decides is `hasProductId()`: a `delete` guard written with `== null` never stops a delete of the whole table, and the compiler says nothing.

**Criteria do not travel**: a client asks through an action, and the action's implementation makes the criteria on the server from its request ([ADR 0109](adr/0109-entities-and-criteria-have-no-codec.md)).

**A request restored from its operator and values is checked, never dropped** (`Criterion.restore`): an operator with the wrong number of values, a `null` where null never compares (`GT`, `LIKE`, `BETWEEN`…), a pattern search on a field that is not text, a value that does not read as the field's type (`""` for a number) — each is refused (`InvalidRequestException`). A `null` operand of `EQ`/`NE` is `IS NULL`/`IS NOT NULL`; an `IN` holding it matches its other values or nothing (`IN (...) OR IS NULL`). Dropped, such a request would leave the field set with no condition behind it, and a `delete` guarded by "the key is set" would go out without a `WHERE`. The translator refuses it too, for a criterion built on the server.

### Ordering: provisioned concepts, not fields

The `OrderBy` of each `XxxCriteria` is **not** a list of sortable fields with a direction. Each constant is a **whole ordering** — a concept — whose name states the effect obtained, and the translation decides which columns achieve it:

```java
public enum OrderBy {
    OLDEST_FIRST,          // insertion order
    NEWEST_FIRST,
    NAME_A_TO_Z,           // ORDER BY NAME asc, ID asc
    CHEAPEST_FIRST,        // ORDER BY PRICE asc, ID asc
    MOST_EXPENSIVE_FIRST,
}
```

Each entry names the **perceived effect**, not the column and direction: the caller does not pick a field and a direction, it picks an ordering that the application provisioned.

**The list is short on purpose.** A new ordering comes in by decision, and it comes in together with the index that supports it — that keeps explicit what the database must withstand. Offering free ordering by any field would look generous and would produce a full scan on the first large query. The indexes live in `DBCreate`, next to the table, with a comment stating which ordering each one serves.

Two practical consequences of the design:

- **The choice of columns lives in the repository**, not in the criterion. `MOST_RECENT_PURCHASE_FIRST` orders by `BUYDATE desc, ID desc`; the caller does not need to know that.
- **Every ordering by a non-unique field breaks ties by the key.** Without that, two runs of the same query may return the rows in different orders — and, with slicing, bring different sets.

### Ordering by terms: a list that sorts by its fields

A grid that sorts by its columns, one or more, each with a direction, orders by terms
([ADR 0125](adr/0125-a-lists-order-is-typed-terms-from-the-address-to-the-criteria.md)): a criteria field
`List<SortTerm<Field>>` over an enum of the fields it offers, which the repository turns into `ORDER BY`, the key
last. The action's contract has an enum of its own with the same names, and the implementation goes from one to
the other with `SortTerm.as(action.sort(), XxxCriteria.Field.class)`. The list of fields is short for the same reason
as a provisioned ordering's: each one is an order the database is ready for.

### Ordered and sliced child collection

**With no order asked for, rows come by key** — at the top of a query and inside a collection: a slice of rows in no order is no page, and PostgreSQL changes the order of rows it does not sort when one is updated.

A 1:N collection declared with `addBeanListField` can be ordered and sliced by the projection itself (the projection values come by a static import, `import static br.com.wdc.framework.domain.projection.ProjectionValues.PV;`). The order comes from the `OrderBy` of the criterion the collection carries; the slice, from `withLimit`/`withOffset`:

```java
var items = PV.singletonList(itemPrj, new PurchaseItemCriteria()
                .withOrderBy(PurchaseItemCriteria.OrderBy.MOST_EXPENSIVE_FIRST))
        .withOffset(1)
        .withLimit(2);

var prj = new Purchase()
        .withId(PV.i64)
        .withItems(items);
```

For the repository to know how to translate the `OrderBy`, it registers the translation once:

```java
.setOrdering(PurchaseItemRepositoryImpl::orderingOf)
```

**The shape of the SQL is the best each database takes.** The programmer does not write this query: the builder makes it, so it is the builder's to make it the fastest the dialect allows, even when that means a different shape for each (`JsonDialect.supportsCorrelatedDerivedTable`).

The collection comes out of a subquery correlated with the parent row (`child.fk = parent.id`). The obvious path is to cut it in a derived table, where a plain `ORDER BY ... LIMIT` fits. **PostgreSQL** takes it — a derived table there may refer to the outer row — and the rows are read once:

```sql
(select string_agg(<projection>, ',' ORDER BY "pi4"."price" desc, "pi4"."id" asc)
   from (select "pi3".* from "en_purchaseitem" as "pi3"   -- the slice: filtered, ordered and cut
          where "pi3"."purchaseid" = "p1"."id"            -- correlation with the parent
          order by "pi3"."price" desc, "pi3"."id" asc
          offset ? rows fetch next ? rows only) as "pi4")
```

**H2** does not: a derived table there cannot see the outer scope (*column parent.id not found*), and it has no `LATERAL`. What it takes, and what the framework emits for it:

```sql
(select LISTAGG(<projection>, ',') WITHIN GROUP (ORDER BY "pi2"."ID" desc)
   from "EN_PURCHASEITEM" "pi2"
  where "pi2"."PURCHASEID" = "p1"."ID"                    -- correlation with the parent
    and "pi2"."ID" in (select "pi3"."ID"                  -- slice: correlated subquery,
          from "EN_PURCHASEITEM" "pi3"                    -- which can see the parent
         where "pi3"."PURCHASEID" = "p1"."ID"
         order by "pi3"."ID" desc
         offset ? rows fetch next ? rows only))
```

That is: the **order goes inside the aggregation** on both (`LISTAGG ... WITHIN GROUP` in H2, `string_agg(... ORDER BY ...)` in PostgreSQL) — only there is it the order of the array. On H2 the **slice comes out as an `IN` over the primary key** — the PK comes from the table generated by jOOQ, with no declaration — which repeats the collection's filter, so the cut falls on the already-filtered set; it reads the rows to choose the keys and then each kept row again by its key, which the derived table avoids (about a fifth faster on PostgreSQL 18, measured over 400,000 child rows).

**Each foreign key has its index** (made with its table in `DBCreate`, and by the baseline migration in a database from before): it is what a row's related rows are read by. H2 makes one for each foreign key on its own; PostgreSQL does not, and without it each parent read with its collection scans the whole child table — some 300 to 500 times slower in the same measurement.

Without ordering or slicing, the query is the plain one — same SQL, same plan.

A dialect that cannot order inside the aggregate **refuses** the request with an exception, instead of returning the collection out of order: a wrongly ordered result passes as correct, and the error would only show up far away. H2 and PostgreSQL — the two the application uses — honor the order.

### An association projected only by its key generates no subselect

A 1:1 relation declared with `addBeanField` normally becomes a correlated subselect. But the most common projection brings the association **only to load the id** — and that id is already in the row, in the foreign key column. Fetching it from the other side is a query to find out what is already known.

By declaring the key in the relation, the framework builds the object from the row itself:

```java
.addBeanField("product", pi -> pi.product(), (pi, v) -> pi.withProduct(v), ProductRepositoryImpl.QUERY,
        cq -> cq.dsl().where().and(cq.getChildTable().ID.eq(cq.getSuperTable().PRODUCTID)),
        key -> key.addI64("id", t -> t.PRODUCTID))
```

The names declared in `key` are those of the **child's JSON** (`"id"`), and the columns are those of **this** table (`PRODUCTID`) — that is how the reader on the other side recognizes the object.

The shortcut is conditional: `JsonQuery.projectsBeyond(...)` asks whether the association's projection requests anything beyond the key. If it does, the query takes the subselect path. With `PurchaseItem.newProjection()`, which projects `purchase` and `product` with id only, the two per-row subselects disappear:

```sql
-- without the key declaration: two correlated subselects per row
KEY 'product' VALUE (select ... from "EN_PRODUCT" "p2" where "p2"."ID" = "pi1"."PRODUCTID")

-- with it: the key comes from the row itself
KEY 'product' VALUE JSON_OBJECT(KEY 'id' VALUE "pi1"."PRODUCTID")
```

A key whose every column is `NULL` names no row, so the shortcut gives no object, as the subselect finds none: `CASE WHEN "pi1"."PRODUCTID" IS NULL THEN NULL ELSE JSON_OBJECT(...) END`. A nullable relation reads as `null` by either path ([ADR 0113](adr/0113-a-relation-whose-key-is-null-reads-as-no-bean.md)).

### Organization: one package per entity

Packages follow the **entities**, not the class types. Each entity gathers in a single package everything that concerns it — model, query criterion and repository contract:

```
domain/
  product/      Product, ProductCriteria, ProductRepository
  user/         User, UserCriteria, UserRepository
  purchase/     Purchase, PurchaseCriteria, PurchaseRepository
  purchaseitem/ PurchaseItem, PurchaseItemCriteria, PurchaseItemRepository

  security/     Role
  StoreConfig, StoreTransactions
```

This way, touching an entity means touching a single folder, and a new entity is born as a complete package — instead of three files scattered across three technical packages. Entities and criteria stay on the server, so they have no codec: what crosses the network is an action's request and answer, records with their own `JsonCodec`.

### Models

Simple POJOs with encapsulated state and a **fluent API** — the same surface as the `XxxCriteria`: an accessor `field()` and a setter `withField(...)` that returns `this`. No persistence annotations, and nothing to extend or implement:

```java
public class Product {

    private Long id;

    public Long id() {
        return id;
    }

    public Product withId(Long id) {
        this.id = id;
        return this;
    }

    // ... name, price, description, image follow the same pair
}
```

This keeps construction readable in a single expression, including relations:

```java
var prj = new PurchaseItem()
        .withId(PV.i64)
        .withAmount(PV.i32)
        .withPurchase(new Purchase()
                .withId(PV.i64));
```

No `@Entity`, `@Column`, `@JsonProperty`. The model is pure Java. The one that knows how to map it to the database is the `persistence` module.

### Repositories as Injectable Interfaces

Each entity has a repository interface that defines the available operations:

```java
public interface ProductRepository extends Repository<Product, ProductCriteria, Long> {
    AtomicReference<ProductRepository> BEAN = new AtomicReference<>();

    // Inherited from Repository<E, C, K>: insert, update, insertOrUpdate(newBean, oldBean),
    // delete, count, fetch(criteria, offset, limit), fetchPage, ...

    // Lookup by key: a ProductCriteria with equality on the primary key.
    @Override
    default Product fetchById(Long productId, Product projection) {
        if (productId == null) {
            return null;
        }

        var found = fetch(new ProductCriteria()
                .withProductId(productId)
                .withProjection(projection != null ? projection : newProjection()), 0, 1);

        return found.isEmpty() ? null : found.get(0);
    }

    default byte[] fetchImage(Long productId) {
        return fetchImage(productId, null);
    }

    byte[] fetchImage(Long productId, Integer size);

    boolean updateImage(Long productId, byte[] image);
}
```

The `default` lives in the entity's interface because that is what knows which criterion field is the
key; the generic `Repository` only knows the type `C`. With that, looking up by key is the
same query as the others, with the same handling of projection, security and transaction.

`Repository` extends **`ReadOnlyRepository<E, C, K>`**, which holds only the reads: `count`, `fetch`, `fetchPage`, `fetchById` and `newProjection`. An entity the application only reads (a report, a database view, a dashboard) extends the read-only contract and has no writes to refuse. The four entities of the WDC Store are written, so they all extend `Repository`.

The static `BEAN` field is the injection point — a lightweight Service Locator based on `AtomicReference`. The concrete implementation is registered when the server starts (`StoreRepositoryBootstrap`):

```java
ProductRepository.BEAN.set(new ProductRepositoryImpl());
```

The repositories are the server's own: the implementations of the actions and the server's services consume them, and simply do:

```java
var products = ProductRepository.BEAN.get().fetch(criteria);
```

And they do not know — nor need to know — which database the products came from.

---

## Criteria — Queries without SQL Strings

Instead of receiving filters as loose parameters or SQL strings, each repository works with a typed criterion object. The criterion is a class with a fluent API:

```java
var criteria = new ProductCriteria()
        .withName("Coffee")
        .withOrderBy(ProductCriteria.OrderBy.NAME_A_TO_Z);

var firstPage = ProductRepository.BEAN.get().fetch(criteria, 0, 20);   // offset and limit are fetch arguments
```

**Why is this good?**

1. **Type-safe** — there is no `fetch("name like ?", "%java%")`. If the field does not exist, it does not compile.
2. **Composable** — the `persistence` layer implements `ApplyConditions`, which translates the criterion into a jOOQ `Condition`. This lets one repository's filter be reused inside another's subqueries.

---

## Selective Projection — Load Only What You Need

An uncommon and very powerful feature: the caller controls which fields are loaded. The projection is an object of the same type as the model, where non-null fields mean "I want this field":

```java
// I only need id and name — no price, description or image
var projection = new Product()
        .withId(PV.i64)
        .withName(PV.str);        // import static ...ProjectionValues.PV

var product = ProductRepository.BEAN.get().fetchById(42L, projection);
// Generated SQL: SELECT JSON_OBJECT('id', p.ID, 'name', p.NAME) FROM EN_PRODUCT p WHERE p.ID = 42
```

Without the projection, jOOQ would generate `SELECT JSON_OBJECT('id',...,'name',...,'price',...,'description',...,'image',...)` — including the `image` field, which may be a heavy blob. The projection makes this surgical.

---

## The Persistence Module — The Implementation

The `persistence` module implements the repositories using **jOOQ** as a type-safe query builder, **H2** as the embedded database and the **JsonQueryBuilder** framework (module `framework.jooq`) for declarative bean↔table mapping.

### The schema and its migrations

`DBCreate` (`store.scripts`) holds the DDL of every table, as it is now: a database it creates gets the schema whole, foreign keys and indexes included. A database made before a change is brought to it by a migration (`Migration`, run by `MigrationRunner`), whose steps run once each and are recorded in `EN_MIGRATION_LOG`; a start runs only the steps the log does not hold, and looks at nothing else of the schema ([ADR 0062](adr/0062-the-schema-changes-by-recorded-migrations.md)). A database from before the log runs every migration, starting with the baseline (`Migration0001Baseline`), which makes only what it lacks of the schema the log came in with. The details, and how to add one: the [scripts README](../fontes/br.com.wdc.store/br.com.wdc.store.scripts/README.md#migrations).

Every row that names another refers to it: a purchase to its user, an item to its purchase and its product, a session and a persistent sign-in to their user. None deletes in cascade: a delete of a user ends its sessions and removes their rows and its persistent sign-ins first (`UserRepositoryImpl.delete`); a user with purchases is not deleted. A sign-in challenge and a failed sign-in are kept by login, which may name no user, and refer to none.

### The data guard

Every statement of the store's `DSLContext` goes through `DataGuardListener` (`framework.jooq`), whoever runs it — an action's implementation or a service of the server:

- a value no column can hold is refused before the statement runs (`InvalidRequestException`): text with half of a surrogate pair — H2 stores it and then fails to read the row back, so every listing of the table would fail with it —, a NaN or infinite number, and a day or a moment outside the years 1 to 9999;
- a moment or a time of day is cut at the microsecond, never rounded: `23:59:59.9999999` would be `24:00:00`, and the last moment of the year 9999 a year no reader parses. A value written is cut further, at the fractional digits its column declares (`TIMESTAMP(0)`: the second; `TIME(3)`: the millisecond), by what writes it: `ChangedColumns`, `NewColumns`, and a statement written by hand through `DataGuardListener.cut(value, column)` (`insertInto(EN_VISIT).set(EN_VISIT.AT, cut(at, EN_VISIT.AT))`); rounded, `23:59:59.7` in a `TIMESTAMP(0)` would be the next day. A value compared is not cut at the column's digits: the database compares it whole, so `AT >= 10:00:00.5` does not find `10:00:00`;
- a change the data refuses (SQLState class 23: a reference to a row that does not exist, a required field without a value, a value already taken) becomes a `ConstraintViolationException`: the request is wrong, not the server.

A day and a wall-clock time are bound as they are, with no zone: jOOQ's own binding passes them through the JVM's zone and calendar, so `2026-03-29T02:30` in Berlin would be written as an hour later, and a day before 1582 as another. `GenerateJooqSchema` gives every `DATE` and `TIMESTAMP` column the types of `Zoneless` (`framework.jooq`), a field made by hand takes `Zoneless.DAY` or `Zoneless.WALL_CLOCK` (`Zoneless.of(field)` keeps the digits it declares), and `ChangedColumns` and `NewColumns` bind every value that way ([ADR 0142](adr/0142-a-value-is-written-as-the-database-keeps-it-and-read-back-as-it-was.md), [0157](adr/0157-bytes-bound-as-bytes-a-moment-as-its-column-declares-and-only-the-tested-databases.md)). Bytes are bound with `setBytes` (`Binary.BYTES`, given to every binary column): jOOQ's own binding makes a `Blob` on H2, which the session keeps for minutes.

The JSON reader and writer refuse the same text at the edges (`JsonSyntaxException`), so a client is told before anything is sent.

Every write belongs in a transaction (see [Transactions](#transactions--atomicity-and-dual-jtajdbc-mode)), and not only for atomicity: H2 renders a `RETURNING` as `SELECT ... FROM FINAL TABLE (INSERT ...)`, which, failing a foreign key in autocommit, throws and still keeps the row. In a transaction the failure rolls it back.

### The row cap

A query returns at most 1000 rows (`RowCap`, in `framework.domain.repository`): a `limit` or page size above it is refused, and a `fetch` without `limit` that would return more is refused rather than cut short — a list cut at the cap would look complete. A projected collection is not bounded by the library: the repository a query starts from checks the projection it is asked for (`JsonQueryBuilder.setProjectionCheck`, [ADR 0036](adr/0036-the-row-cap-holds-for-collections.md)) and says which of its collections must be asked with a limit, and of how many rows at most (`RowCap.requireLimit`) — in the Store, the items of a purchase, at most `PurchaseRepository.MAX_ITEMS` — and which nesting of its data is a repetition: an item's purchase with its items, and a purchase's items with their purchase's items again, are refused. The cap is part of the repository's contract, so an action that asks for too much fails the same wherever its presenter runs; the actions that take a slice refuse one above the cap themselves (`api.INVALID_INPUT`).

### JsonQuery — Declarative Bean↔Table Mapping

Instead of an annotation-based ORM, the mapping is defined in code, in a static, immutable object called `QUERY`. Each repository defines its own:

```java
public static final JsonQuery<Product, EnProduct> QUERY = new JsonQueryBuilder<Product, EnProduct>()
        .setAlias("p")
        .setBeanFactory(Product::new)
        .setTableFactory(EN_PRODUCT::as)
        .addI64("id",          p -> p.id(),          (p, v) -> p.withId(v),          t -> t.ID)
        .addStr("name",        p -> p.name(),        (p, v) -> p.withName(v),        t -> t.NAME)
        .addF64("price",       p -> p.price(),       (p, v) -> p.withPrice(v),       t -> t.PRICE)
        .addStr("description", p -> p.description(), (p, v) -> p.withDescription(v), t -> t.DESCRIPTION)
        .addBin("image",       p -> p.image(),       (p, v) -> p.withImage(v),       t -> t.IMAGE)
        .build();
```

Each line describes a field with lambda functions:
- `getter` — how to read the field from the bean (for projection)
- `setter` — how to write the field into the bean (after deserialization)
- `column` — which jOOQ table column corresponds to it

`JsonQueryBuilder` uses these descriptors to:
1. Generate `SELECT JSON_OBJECT(...)` including only the fields with a non-null getter in the projection
2. Deserialize the JSON returned by the database straight into the bean, without reflection
3. Reuse the same mapping in lazy relation subqueries

**The query the database receives for a `fetch` without partial projection:**

```sql
SELECT JSON_OBJECT(
    'id',          p.ID,
    'name',        p.NAME,
    'price',       p.PRICE,
    'description', p.DESCRIPTION
) FROM EN_PRODUCT p
WHERE p.ID = 42
```

> The `image` field is omitted because it is `byte[]` — heavy binary served by a dedicated endpoint.

Dates keep their kind ([ADR 0112](adr/0112-a-mapping-reads-a-day-and-a-wall-clock-time-as-they-are.md)): `addDay` maps a `DATE` to a `LocalDate`, `addLdt` a `TIMESTAMP` to a `LocalDateTime` (the wall-clock time), `addTim` a `TIME` to a `LocalTime`, `addOdt` a `TIMESTAMP WITH TIME ZONE` to an `OffsetDateTime`, and `addUtc` an instant kept in a `TIMESTAMP` as UTC to an `OffsetDateTime` (written with `toUtcLdt`; the purchase date).

#### The ambient of a query

A column may depend on the request: a translated name reads the column of the user's language. The application declares what its queries depend on in a record of its own, `implements QueryAmbient`, and each callback of the mapping may take the `QueryContext` next to the table:

```java
record StoreAmbient(String language) implements QueryAmbient {}

.addStr("name", p -> p.name(), (p, v) -> p.withName(v),
        (t, ctx) -> ctx.ambient(StoreAmbient.class).language().startsWith("pt") ? t.NAME_PT : t.NAME)

QUERY.withAmbient(new StoreAmbient("pt-BR"))
        .fetchToList(prj, (t, q, ctx) -> q.where(...));
```

The ambient is given with the query (`withAmbient` answers a copy), never read from a thread; a callback that reads it from a query asked without one fails naming the query.

#### Joins on demand

A table a few fields read is a `JsonJoin`: its name and how it joins (`new JsonJoin<>("owner", (t, ctx, alias) -> new JsonJoin.Spec<>(EN_USER.as(alias), ...))`). A callback asks it with `ctx.join(t, OWNER)`, and only a query that reads such a field gets the join, once, whatever reads it: a column, a condition, an order, an aggregate.

#### A page and its total in one statement

`ReadOnlyRepository.fetchAndCount(criteria, offset, limit)` answers `Counted(items, totalItems)`, and `fetchPage` is made of it. A repository over a `JsonQuery` answers it in one statement, `QUERY.fetchAndCount(prj, where, order, offset, limit)`: the total is a column of each row, and only a slice past the end asks the count again (the Store's purchases). `fetchPage` answers a page past the last as the last one (and with no row the first, empty), asking it again from the total only then: `Page.page()` is the page shown.

#### Aggregates and distinct values

`QUERY.aggregate(spec)` groups and measures without SQL strings:

```java
QUERY.aggregate(new AggregateSpec<EnPet>()
        .groupBy("species", "species")
        .measure("pets", Measure.count())
        .measure("weight", Measure.<EnPet>avg("weight").withScale(2))
        .orderBy("pets", true)
        .limit(5));
```

A group is a mapped field or an expression; a `Measure` is a count, a count of distinct, a sum (of one field or of several, `sumOf`), an average, a min, a max, or the first or last by another field, each optionally filtered. `per(keys...)` limits the rows within each group of those keys. The rows are `AggregateRow`s, read by name.

`DistinctValuesRepository.distinctValues(field, criteria, options)` lists a field's values with their counts, for a filter picker: the blank first, at most a limit and whether there are more, and with a text those that start with it before those that contain it, folded. `QUERY.distinctValues(field, where, options)` answers it. `Criteria.without(criteria, "species")` copies a criteria without the named fields, so a picker counts over the other filters and not its own.

---

### Lazy Relations — Subqueries without N+1

The classic ORM problem is N+1: loading a list of purchases and, for each purchase, firing a separate query to fetch its items. `JsonQueryBuilder` solves this with **declarative correlated subqueries**:

```java
public static final JsonQuery<Purchase, EnPurchase> QUERY = new JsonQueryBuilder<Purchase, EnPurchase>()
        // ... direct fields ...
        .lazy(qb -> {
            // 1:1 relation — Purchase → User
            qb.addBeanField("user", p -> p.user(), (p, v) -> p.withUser(v),
                    UserRepositoryImpl.QUERY, cq -> {
                        var enPurchase = cq.getSuperTable();
                        var enUser = cq.getChildTable();
                        cq.dsl().where()
                            .and(enUser.ID.eq(enPurchase.USERID));
                    });

            // 1:N relation — Purchase → Items
            qb.addBeanListField("items", p -> p.items(), (p, v) -> p.withItems(v),
                    PurchaseItemRepositoryImpl.QUERY, cq -> {
                        var enPurchase = cq.getSuperTable();
                        var enPurchaseItem = cq.getChildTable();
                        cq.dsl().where()
                            .and(enPurchaseItem.PURCHASEID.eq(enPurchase.ID));
                    });
        })
        .build();
```

`lazy(...)` declares that these fields are loaded only when the projection includes them. When included, the framework generates a single query with correlated subselects:

```sql
SELECT JSON_OBJECT(
    'id',    pu.ID,
    'user',  (SELECT JSON_OBJECT('id', u.ID, 'name', u.NAME)
              FROM EN_USER u WHERE u.ID = pu.USERID),
    'items', (SELECT JSON_ARRAYAGG(JSON_OBJECT('id', pi.ID, 'amount', pi.AMOUNT, ...))
              FROM EN_PURCHASEITEM pi WHERE pi.PURCHASEID = pu.ID)
) FROM EN_PURCHASE pu WHERE ...
```

**One query. Zero N+1. Regardless of how many purchases are returned.**

### Updates — Only the Columns That Changed

An `update(newBean, oldBean, projection)` writes a field only when the projection marks it and its value differs from the old bean's (`Repository.changed`). `ChangedColumns` makes that a list, one call per column, and sends the UPDATE only when one was set ([ADR 0133](adr/0133-an-update-sets-the-columns-whose-fields-changed.md)):

```java
var columns = ChangedColumns.of(dsl(), EN_USER, newBean, oldBean, projection);
var loginChanged = columns.setAll(User::userName, UserRepositoryImpl::loginColumns);   // the login and its key
var passwordChanged = columns.setIf(User::password, Objects::nonNull, EN_USER.PASSWORD,
        UserRepositoryImpl::requireVerifier);
columns.set(User::name, EN_USER.NAME);
var rolesChanged = columns.set(User::roles, EN_USER.ROLES);

var updated = columns.execute(EN_USER.ID.eq(newBean.id()));     // false, and no UPDATE, when none was set
if (updated && (loginChanged || passwordChanged || rolesChanged)) {
    endSessionsOf(newBean.id());
}
```

A getter may derive its value (a related entity's id), a conversion runs only for a column that is set and gets a `null` too (it may give a required column its value for none), and each `set` answers whether it set its column, for what the update does after it; `changed(getter)` asks the same of a field no column holds, and `put(column, value)` (`putExpression(column, field)` for an expression; a part of a query given as a value is refused, wherever it is given) sets one for a rule that reads more than one field (`PurchaseItemRepositoryImpl`: the price, recomputed when the product or the price changes).

### Inserts — The Fields It Carries

An `insert(bean, projection)` writes a field when the projection marks it and the bean gives it a value; `insert(bean)` has no projection, and writes every field with a value. A field left out leaves its column to its default. `NewColumns` makes that a list, one call per column in a chain ([ADR 0149](adr/0149-an-insert-writes-the-fields-it-carries.md)):

```java
var inserted = NewColumns.of(dsl, EN_PRODUCT, product, projection)
        .put(EN_PRODUCT.ID, product.id())                                     // the key: the repository's own
        .set(Product::name, EN_PRODUCT.NAME)
        .set(Product::price, EN_PRODUCT.PRICE, BaseRepositoryImpl::decimal)    // gets the null too, as in an update
        .set(Product::description, EN_PRODUCT.DESCRIPTION)
        .set(Product::image, EN_PRODUCT.IMAGE, ProductRepositoryImpl::imageOrNull)
        .insert()
        .returning(EN_PRODUCT.PRICE)
        .fetchOne();
```

A getter may derive its value, and is applied to the projection too (`Purchase::userId`). A conversion runs for each field the projection marks (every field, with none) and gets a `null` too, as in an update, so it may give a required column its value for none (`v -> Boolean.TRUE.equals(v)`); a `null` it gives leaves the column out ([ADR 0150](adr/0150-an-inserts-conversion-gets-the-null-too.md)).

Both lists of columns take the same three forms of a field that is not written as it is ([ADR 0151](adr/0151-a-related-key-and-a-code-in-one-line.md)):

```java
import static br.com.wdc.framework.jooq.Columns.keyOf;
import static br.com.wdc.framework.jooq.Columns.orNull;

columns.set(keyOf(Pet::breed, Breed::id), EN_PET.BREED_ID);                  // a related key, null when the relation is
columns.set(Pet::size, EN_PET.SIZE, orNull(Enum::name));                      // a code: a conversion that keeps the null
columns.set(Pet::neutered, EN_PET.NEUTERED, v -> Boolean.TRUE.equals(v));     // a value for none: a plain lambda
```

A related key goes in the getter, not in a conversion: an update compares the getter's values, and a related bean has no `equals`. Applied to a projection, `keyOf` gives the nested projection's key when the relation is marked, so the projection still picks the column. A list of related entities, whose rows an update writes in a table of their own, is asked about by its keys, in order: `columns.changed(keysOf(User::units, Unit::id))`; the list itself would count as changed every time. A list the owner edits with itself (an order's items) is compared by the values the update writes, since its keys do not tell an edit. An entity that offers the key for other uses keeps it (`Purchase::userId`). `put(column, value)` and `putExpression(column, field)` are the repository's own, the key or a value from outside the bean, which the projection does not pick (`PurchaseItemRepositoryImpl`: the product and its price, a subquery). `setNull(column)` writes `NULL` into a column that has a default, `carries(getter)` tells whether a field goes in, and `insert()` hands the jOOQ step for `returning(...)` and `onConflict(...)` (`PurchaseRepositoryImpl`: a purchase under its checkout). A moment is cut at its column's digits, as in an update.

---

## RBAC Security — Roles, and Authorization per Action

The security contracts are defined in the domain — not in the persistence layer, not in HTTP: who the requester is (`SecurityContext`), how they authenticate (`AuthenticationService`), and which roles exist (`Role`). Who may do what is decided by each action, for its one use, in its implementation.

```mermaid
graph TD
    subgraph Domain["domain — Contracts"]
        Role["Role<br/><small>ADMIN, CUSTOMER, MANAGER</small>"]
        SecCtx["SecurityContext<br/><small>userId, userName, roles</small>"]
        AuthSvc["AuthenticationService.BEAN"]
    end

    subgraph Persistence["framework-auth — sign-in and sessions (server)"]
        AuthImpl["AuthenticationServiceImpl<br/><small>SCRAM-SHA-256 + JWT</small>"]
        AccessCtx["AccessContext<br/><small>Concrete SecurityContext: the session, its user and roles</small>"]
    end

    subgraph Api["api.server / api.impl — the actions"]
        Invoker["ApiInvoker<br/><small>access token → user, for each call</small>"]
        Impls["XxxImpl<br/><small>who may take the action, what it reaches</small>"]
    end

    AuthSvc -->|"implemented by"| AuthImpl
    AuthImpl -->|"produces"| AccessCtx
    Invoker -->|"ApiContext (user)"| Impls
```

The sign-in is **SCRAM-SHA-256**: the password never travels, and the database stores only verifiers ([security-architecture.md](security-architecture.md#sign-in-with-scram-sha-256)). Its actions are `SignInChallenge` and `SignIn`:

```
1. Client → POST /api/auth/challenge { userName }
   ← { nonce, salt, iterations, expiresAt }

2. proof = Scram.respond(userName, password, challenge)   // PBKDF2 over the password's MD5 digest

3. Client → POST /api/auth/login { userName, proof, nonce }
   ← { user, accessToken, refreshToken, expiresAt, serverSignature, persistentToken }   // the client checks the signature

4. Every other action: Authorization: Bearer <accessToken>
```

`ApiInvoker` resolves the access token of each call to its user and hands it to the implementation in its `ApiContext` (`context.user()`, `requireUser()`, `requireRole(...)`); nothing keeps the user in a thread. An action its contract does not mark public is refused without a session (`api.SESSION_EXPIRED`, 401) before its request is read; the database out of reach while the token is resolved is `api.UNAVAILABLE` (503).

`Role` is only the list of roles — `ADMIN`, `CUSTOMER`, `MANAGER` —, parsed from the user's `roles` column. What a user may do is the rule of each action: a purchase is recorded for the user of the session, whatever the request says (`PurchaseCreateImpl`); a receipt and the list of purchases are only the signed-in user's own (`ReceiptQueryImpl`, `PurchasesPageQueryImpl`). Details: [docs/security-architecture.md](security-architecture.md).

---

### After the commit — `afterCommit`

Some effects of a write must wait for the commit: if they happen inside the transaction and it rolls back, they announced something that never happened. `TransactionService.afterCommit(task)` schedules a task for after the commit of the current **physical** transaction:

- it runs only if the transaction commits, in scheduling order, after the connection is returned and with no transaction current; a rollback (exception or `setRollbackOnly`) discards it;
- inside a `required` that joined another transaction, it waits for the outer commit; inside a `requiresNew`, it runs at that one's commit;
- without a transaction, it runs at once;
- a task that fails goes to the log and stops neither the next tasks nor the caller, since the commit already happened.

It works the same in both modes of `TransactionServiceImpl` (JDBC and JTA).

The WDC Store uses it for the **product image cache**. `ProductRepositoryImpl` keeps each image it read outside a transaction in memory (`ProductImageCache`), and drops it in an `afterCommit` of the write that changed it (`updateImage`, an `update` of the image, a `delete`). Dropping it inside the transaction would let a read in between, which still sees the committed old image, put it back. The same `afterCommit` tells whoever listens (`ProductImageCache.onChanged`): with several backend instances, their mesh, so the others drop their copy too ([running-several-instances.md](running-several-instances.md)).

## Actions — What the Presenters Ask of the Server

The presenters do not talk to the repositories. Each thing they need from the server — read a product, record a purchase, sign in — is an **action**: an immutable class of the API contract (`br.com.wdc.store.api`, a package per subject: `product`, `purchase`, `session`), named by its subject and a verb. The request is gathered with `withXxx(...)` setters, each answering a copy, and the application's runner carries it out, answering the action's `Outcome` — the body, the timing of the call, and what the case reads from the answer's headers ([ADR 0049](adr/0049-an-action-answers-its-outcome.md), [ADR 0060](adr/0060-an-action-declares-its-contract-and-the-application-runs-it.md)):

```java
var product = this.app.actions().run(new ProductQuery()
        .withProductId(id))
        .product();
```

This keeps the presenter about the screen — what to show, where to go — and gives every access to the data a name, a route, a rule of its own and a test of its own (`StoreActionTest` exercises them without a view).

### One contract, two runners

An action implements `ApiAction<Outcome>` and declares its static `CONTRACT`: the method, the route, the subject, the summary, the answer, the errors it may answer, whether it is public, its parameters and its body, each a typed field with its doc. The contract writes the action into a request, reads it back, and makes the `Outcome` of the reply:

```java
public final class PurchaseCreate implements ApiAction<PurchaseCreate.Outcome> {

    public static final Contract CONTRACT = new Contract();

    private final String checkoutId;
    private final List<PurchaseLine> lines;

    // withCheckoutId(...) and withLines(...) answer a copy; checkoutId(), lines()

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    public record Outcome(Long purchaseId, ApiTiming timing) {
    }

    // Checkout and PurchaseLine, the records it carries

    public static final class Contract extends ActionContract<PurchaseCreate, Long, Outcome> {

        private final ActionBody<Checkout> checkout = body(Checkout.CODEC, Checkout.class,
                "The checkout: its id and the lines to buy");

        private Contract() {
            super(HttpMethod.POST, "/purchases", "purchase", "Records a purchase of the signed-in user",
                    ActionAnswer.of(Codecs.LONG, Long.class), PurchaseStructs.Error.INVALID_ITEM,
                    PurchaseStructs.Error.PRODUCT_NOT_FOUND);
        }

        @Override
        protected void write(ActionRequest request, PurchaseCreate action) {
            request.setBody(checkout, new Checkout(action.checkoutId(), action.lines()));
        }

        @Override
        protected PurchaseCreate read(ActionRequest request) {
            var received = request.body(checkout);
            return new PurchaseCreate()
                    .withCheckoutId(received.checkoutId())
                    .withLines(received.lines());
        }

        @Override
        protected Outcome outcome(ApiReply<Long> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }
}
```

The contract checks itself (`validate()`: the route's variables are its path parameters, a `GET` has no body, no error is declared twice), and a field the request needs and does not carry is refused by it or by its codec (`Codecs.required`) with `api.INVALID_INPUT`. Requests and answers are `@JsonRecord` records whose `JsonCodec` is generated at compile time from their components (ADR 0134), never read by reflection, so the contract compiles to the browser with TeaVM. Every action is listed in `StoreApi.ALL`.

- **On the server** (the backend, Vaadin, SWT, the remote views): `StoreApiImpls.start(...)` builds the `ApiRegistry` with one implementation per contract (`XxxImpl implements ApiCall<Xxx, Body>`, in `br.com.wdc.store.api.impl`, registered by its constructor and made for each call) and starts it with `requireExactly(StoreApi.ALL)`, which refuses an action without an implementation, an implementation not declared, an unsound contract, and two contracts with the same method and route. A presenter there runs its actions through `StoreApiImpls.actions(session)`, a `LocalActionRunner`: it writes the request from the contract, as over the network, and runs the implementation in the process, with the session's user resolved for that call. It gets the same `Outcome` and never leaves the process.
- **In the browser** (teavm.web): the application's runner is an `HttpActionRunner` over the browser's transport (the remote SWT shell reads the product images the same way, with `JdkApiTransport`). Its transport sends the access token on an action that is not public, renews it once when the server refuses it as expired, and sends `X-Client-Id` on every call and `X-Request-Id` on a write. The backend publishes the actions under `/api` (`JavalinApiRoutes` → `ApiDispatcher`), which reads the action back from the request with the same contract and runs the same implementation.
- **An action that reports how far it got** (`ApiAction.Reporting`, ADR 0116; the image change of a product): its implementation reports through `context.progress(action)`, and a caller that runs it with a sink, `run(action, progress)`, gets the reports. In the process they come as the implementation gives them; over REST the runner asks for a task (`Prefer: respond-async`), follows it where its `Location` says (`/api/tasks/<id>`), 50 ms after the start and then every 250 ms, for the last report, and gets the action's answer once it is done.

Either way the implementation runs through `ApiInvoker`: it resolves the user of the session, refuses an action that is not public without one, runs a write inside the module's transaction, and lets only the expected failures reach the caller as they are.

### The routes

| Method | Route (under `/api`) | Action |
|--------|----------------------|--------|
| `POST` | `/auth/challenge`, `/auth/login`, `/auth/logout`, `/auth/refresh`, `/auth/resume` | `SignInChallenge`, `SignIn`, `SignOut`, `SessionRenew`, `SessionResume` |
| `GET` | `/products`, `/products/prices`, `/products/{productId}` | `ProductListQuery`, `ProductPricesQuery`, `ProductQuery` |
| `GET` / `POST` | `/purchases` | `PurchasesPageQuery` / `PurchaseCreate` |
| `PUT` | `/products/{productId}/price` | `ProductPriceUpdate` (ADMIN or MANAGER) |
| `PUT` | `/products/{productId}/image` | `ProductImageUpdate` (ADMIN or MANAGER; reports its steps) |
| `GET` | `/purchases/{purchaseId}/receipt` | `ReceiptQuery` |
| `GET` | `/session` | `SessionQuery` |
| `GET` / `DELETE` | `/tasks/{task}` | the task of an action that reports, asked with `Prefer: respond-async` (ADR 0116) |

The HTTP method says what the action guarantees: a `GET` reads, with no transaction of its own; a `POST`, `PUT`, `PATCH` or `DELETE` runs inside one transaction of the module ([Transactions](#where-the-transaction-is-opened)), and the same call sent again with its `X-Request-Id` is carried out once: matched by its user and the client's `X-Client-Id`, or, with no user, by the `X-Client-Id` and the body; a write that gives credentials (a sign-in) keeps no answer and is carried out every time. An action shaped for a screen answers what the screen shows, in one call: a purchase and its items are recorded by one `PurchaseCreate`.

The contract of the API is `docs/openapi.json`, written from the same contracts (`OpenApiWriter` over `StoreApi.ALL`, through `GenerateOpenApi` of `framework-codegen`, run by `StoreCodegen` in `store.scripts`) and served by the backend next to the API. `OpenApiSpecTest` checks that the committed document matches the actions — any change to the API shows there as a diff, accepted by generating it again — and that each action is there with its route, its session and every failure it declares.

### Errors

An expected failure is an item of an enum implementing `ApiError`: one per subject (`ProductStructs.Error`, `PurchaseStructs.Error`, `SessionStructs.Error`), and `Api.Error` for every subject (the session expired, forbidden, invalid input, not found, method not allowed, too many requests, unavailable, internal). An item has an HTTP status and a code made of the subject and its name (`purchase.INVALID_ITEM`). The implementation throws `ApiException(item, params)`; over REST it travels as `{"code", "message", "params"}`, and the client throws it again only when the action declared that item. The database out of reach is `api.UNAVAILABLE` (503); any unexpected exception is `api.INTERNAL`, with the detail only in the server's log. Presenters show a failure by its code, from the text catalog.

### Response headers

Every answer under `/api/*`, errors and refusals included, carries:

| Header | Value | Why |
|---|---|---|
| `X-Content-Type-Options` | `nosniff` | the browser does not guess a type other than the one declared |
| `X-Frame-Options` | `DENY` | no page frames the API |
| `Referrer-Policy` | `no-referrer` | addresses of the API do not leak to other sites |
| `Cache-Control` | `no-store`, unless the route set its own | the answers carry user data |
| `Server-Timing` | `total;dur=<ms>` | the time the server spent, shown by the browser's developer tools next to the network time |

They are set in one place, `JavalinApiRoutes` ([ADR 0019](adr/0019-api-response-headers.md)), which also receives each request's whole body before anything answers: one over the server's limit (`config.http.maxRequestSize`) is refused, 413, with the API's failure body (`api.INVALID_INPUT`); one the web server refuses with another status is answered with the error that status means (`Api.Error.ofStatus`). A route that is no action, served beside the API (the product's image), answers the same way through `JavalinApiRoutes.beside(config, path)`.

How to add an action, and how a presenter handles its failures, are in the [presentation README](../fontes/br.com.wdc.store/br.com.wdc.store.presentation/README.md#actions) and its [guide for a new module](../fontes/br.com.wdc.store/br.com.wdc.store.presentation/GUIDE_NEW_MODULE.md).

---

## Complete Flow — From the View to the Database

The diagrams below show the path of a product query started by the Presenter, through its action, in both modes:

```mermaid
sequenceDiagram
    participant Presenter
    participant Action as ProductQuery
    participant Invoker as ApiInvoker
    participant Impl as ProductQueryImpl
    participant Repo as ProductRepositoryImpl
    participant DB as H2

    note over Presenter,DB: Presenters on the server (Vaadin, SWT, remote mode)
    Presenter->>Action: new ProductQuery().withProductId(id)
    Presenter->>Invoker: app.actions().run(action) — LocalActionRunner
    Invoker->>Impl: new ProductQueryImpl(context).run(action)
    Impl->>Repo: fetchById(id, projection)
    Repo->>DB: SELECT JSON_OBJECT(...) WHERE ...
    DB-->>Repo: JSON rows
    Repo-->>Impl: Product
    Impl-->>Presenter: ProductItem
```

```mermaid
sequenceDiagram
    participant Presenter
    participant Action as ProductQuery
    participant Http as HttpActionRunner
    participant API as GET /api/products/{productId}
    participant Invoker as ApiInvoker
    participant Impl as ProductQueryImpl
    participant DB as H2

    note over Presenter,DB: Presenters in the browser (TeaVM)
    Presenter->>Action: new ProductQuery().withProductId(id)
    Presenter->>Http: app.actions().run(action)
    Http->>API: CONTRACT.requestOf(action) + Bearer token
    API->>Invoker: the action, read from the request
    Invoker->>Impl: new ProductQueryImpl(context).run(action)
    Impl->>DB: ProductRepository → SELECT JSON_OBJECT(...)
    DB-->>Impl: Product
    Impl-->>API: ProductItem
    API-->>Http: JSON (ProductItem.CODEC)
    Http-->>Presenter: ProductItem
```

From the Presenter's point of view, the two sequences are indistinguishable.

---


## Transactions — Atomicity and Dual JTA/JDBC Mode

A business operation is rarely a single SQL statement. Completing a purchase, for example, inserts the purchase row **and** one row for each item. If the insertion fails halfway, what is left in the database? In *autocommit* mode — where each `INSERT` is committed on its own — an **orphan purchase** is left, with no items. The classic solution is the transaction: either everything is committed, or nothing is.

The project solves this with a **programmatic transaction layer in the style of EJB CMT (Container-Managed Transaction)**, with a rare property: the same domain code works with a **direct JDBC** transaction (default) or **JTA/XA** (Narayana), switched by configuration — and **without the repositories changing a single line**.

### The contract — `TransactionService`

The abstraction lives in `framework.domain.transaction` (pure contract, no technology). The transaction boundary is always the supplied work (a lambda): on normal return it **commits**, on any exception it **rolls back** and rethrows. The `TransactionContext` handed to the work serves to mark rollback and for introspection.

```java
// per-module holder, populated by the backend (e.g.: StoreTransactions.BEAN.get())
StoreTransactions.BEAN.get().required(tx -> {
    purchaseRepository.insert(purchase);   // purchase + items
    if (businessRuleFailed) {
        tx.setRollbackOnly();              // aborts without throwing an exception
    }
});
```

The propagation attributes mirror EJB (each with a `void` form and a value-returning `…Call` form, avoiding lambda overload ambiguity):

| Propagation | Behavior |
|------------|---------------|
| `required` | Joins the active transaction or opens a new one |
| `requiresNew` | Suspends the active one, opens a new one, resumes at the end |
| `mandatory` | Requires an active transaction (otherwise `TransactionRequiredException`) |
| `supports` | Participates if there is one; otherwise runs without a transaction |
| `notSupported` | Suspends the active one and runs without a transaction |
| `never` | Forbids an active transaction (otherwise `TransactionNotAllowedException`) |

**A participant that fails dooms the transaction.** If a block that joined the current transaction (`required`, `mandatory`, `supports`) throws, the transaction rolls back even when its caller catches the exception and carries on — and whoever opened it gets `TransactionSystemException` instead of the result. Returning the result would report as done a write that was undone. Only `setRollbackOnly()` rolls back without throwing; `isRollbackOnly()` is `true` in both cases. JDBC and JTA behave the same.

### The engine — `TransactionScope` (dual mode)

The implementation (`framework.persistence`) is a *frame* bound to the thread (`ThreadLocal`) that operates in two modes, decided at runtime:

- **JDBC** (default): manages the transaction directly on the `Connection` (`autoCommit=false`, `commit`/`rollback`). No external coordinator.
- **JTA**: delegates `begin`/`commit`/`rollback` to a `TransactionManager` (Narayana); the connection, obtained from a *JTA-aware* `DataSource`, is enlisted as an **XA** resource — enabling 2PC when there is more than one resource.

Re-entrant `required` calls share the **same physical connection** as the *owner*; only the *owner* commits/closes (participants are no-ops).

### How the repositories take part — unchanged

The `*RepositoryImpl` classes stay declarative: they use the shared `DSLContext` and never touch connections or transactions. The link happens at a single point — the `DSLContext` is built on top of a **`TransactionAwareConnectionProvider`** (in `framework.jooq`):

- **inside a transaction**: it hands out the current `TransactionScope`'s connection → all queries in the block share the same physical transaction;
- **outside**: it borrows a standalone connection from the pool (autocommit).

The result: wrapping an operation in `required(...)` makes atomic every query the repositories run inside it — in JDBC and in JTA — without any change to the repositories.

### Where the transaction is opened

The boundary sits in the **write actions**, not in the repositories ([ADR 0041](adr/0041-presenters-reach-the-server-through-actions.md)):

- An action whose method is `POST`, `PUT`, `PATCH` or `DELETE` runs its implementation inside one transaction of the module (`StoreTransactions.BEAN`), opened by `ApiInvoker` — the same in the process, where a presenter on the server calls it, and behind the dispatcher, where it arrives over REST. Completing the purchase (`PurchaseCreate`, run by `CartManager.commit`) records the purchase and its items in that one transaction; a `GET` opens none.
- An implementation that must write in transactions of its own is registered with `registerOwnTransactions`: the sign-in actions, since a refused sign-in still records its failure.
- No transaction crosses the network: a write that takes several rows is one action, one request and one local transaction. A write sent again with the same `X-Request-Id` is carried out once (`IdempotentWrites`, [ADR 0032](adr/0032-a-call-is-carried-out-once.md)): the answer of one that succeeded is kept for two minutes, in this instance's memory, and the same call again gets it without running.

### Configuration and neutrality

The mode is chosen in `application.toml`:

```toml
[database]
# "jta" = Narayana TransactionManager + Agroal pool enlisted in XA
# "non-jta" = direct JDBC (autocommit per statement) — default
transaction = "jta"
```

One principle guides the separation: **the concrete technology (Agroal, Narayana, XA driver) lives in the host** (`cube.backend`), which builds the `DataSource` and the `TransactionManager` and injects them into neutral holders. The `framework.persistence` module stays agnostic — it depends only on `javax.sql.DataSource` and `jakarta.transaction` (standards), never on a pool or TM implementation. Swapping Agroal/Narayana for another stack is a change isolated to the host.

### Per-module context (hexagonal)

There is no global holder for `DataSource` or `TransactionService`. Each **module** exposes its holders as an SPI — `StoreDSLContext` (DSLContext) and `StoreTransactions` (TransactionService) — populated by the **backend (composition root)**, which knows all modules. `TransactionServiceImpl` receives the module's `DataSource` at construction (`Supplier<DataSource>`), so each module has its transaction bound to **its own** database.

Whether the backend gives two modules the same `DataSource` (shared database) or distinct databases is its decision — **transparent to the module**, which only uses its own holder. The JTA `TransactionManager` remains **single per JVM** (coordinator): it is what lets a transaction span several modules/datasources in XA — that is why it is *not* contextualized per module.

---

## Conclusions

The WDC Store data layer shows that it is possible to have **zero duplication of business logic** between a server frontend and a client frontend, as long as the boundary is defined in the right place — in the actions the screens take.

The points that make this architecture robust:

- **Domain without infrastructure dependencies** — models and interfaces that the server's modules reference without dragging in unwanted dependencies
- **Typed criteria** — the same object builds the SQL query, with every request a field can take, and no SQL strings
- **Declarative JsonQuery** — bean↔table mapping without runtime reflection, with selective projection and lazy relations that eliminate N+1
- **Security per action** — each implementation decides who may take it, for its one use; the repositories are not reachable from outside the server
- **A write is one local transaction** — opened for the action, wherever its presenter runs, with no transaction held across requests
- **Symmetric actions** — the same action runs in the server's process or over REST, decided by the runner the application holds

The practical consequence: when a new frontend is added to the system, it inherits all data-access behavior for free — including security, projection and pagination — simply by running the actions, in the process or through `HttpActionRunner`.
