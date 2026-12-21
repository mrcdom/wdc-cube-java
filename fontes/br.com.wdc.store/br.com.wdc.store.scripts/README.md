# br.com.wdc.store.scripts

The module that holds the WDC Store **database schema**: the DDL that creates it, the reference data (seed) that fills it, and the generator that derives the jOOQ classes of `persistence.impl` from that DDL.

## Structure

```mermaid
graph TD
    root["br.com.wdc.store.scripts"]
    root --> sgbd["sgbd/"]
    sgbd --> DBCreate["DBCreate.java<br/><small>Creates the missing tables, sequences and indexes</small>"]
    sgbd --> DBReset["DBReset.java<br/><small>Clears the tables and inserts the seed</small>"]
    root --> codegen["codegen/"]
    codegen --> Gen["GenerateJooqSchema.java<br/><small>Generates the jOOQ classes from DBCreate</small>"]
    codegen --> GenTokens["GenerateDesignTokens.java, GenerateMessages.java<br/><small>The tokens and the UI texts for every view technology</small>"]
    codegen --> GenApi["GenerateOpenApi.java<br/><small>The actions' contract, docs/openapi.json</small>"]
    codegen --> GenView["GenerateViewContract.java<br/><small>The remote views' contract, for every client</small>"]
```

## DBCreate — the schema

`DBCreate` is the **single source of truth** of the schema. It runs its DDL through jOOQ (`dsl.execute(...)`) and detects the dialect from the JDBC URL — PostgreSQL for `jdbc:postgresql:`/`jdbc:pgsql:`, H2 otherwise:

```java
new DBCreate()
        .withConnection(connection)
        .withReset()        // optional: reseed even when every table exists
        .run();
```

`run()`:

1. initializes the dialect's JSON support (`JsonDialect.of(dialect).initialize(connection)`);
2. creates each data table that does not exist yet — `EN_USER`, `EN_PRODUCT`, `EN_PURCHASE`, `EN_PURCHASEITEM` — with its sequence (`SQ_USER`, `SQ_PRODUCT`, `SQ_PURCHASE`, `SQ_PURCHASEITEM`) and its indexes;
3. creates each security table that does not exist yet, without seeding: `EN_LOGIN_FAILURE` (failed sign-ins per account), `EN_USER_SESSION` (the users' sessions), `EN_AUTH_NONCE` (the sign-in challenges in flight) and `EN_PERSISTENT_LOGIN` (the digests of the persistent sign-ins);
4. converts the passwords an older database stored as MD5 digests into SCRAM-SHA-256 verifiers of the same password (widening the column if needed), so every user keeps signing in; a stored value that is neither a verifier nor a digest is left as it is, with a warning, and the start goes on;
5. adds to an older `EN_PURCHASE` the `CHECKOUT_ID` of the checkout that made each purchase, unique per user (ADR 0052);
6. runs `DBReset` when it created any data table or `withReset()` was requested — unless `withSkipReset()` was called.

Each index sits next to its table with a comment naming the `OrderBy` of the criteria it serves (e.g. `IX_PRODUCT_PRICE` for `CHEAPEST_FIRST` and `MOST_EXPENSIVE_FIRST`): a new ordering comes in together with the index that supports it.

Column types that differ between the databases are chosen per dialect: in `EN_PRODUCT`, `NAME` is `VARCHAR` on H2 and `TEXT` on PostgreSQL — compared as written on both, a search that ignores case says so (`ilike`, `containing`) — and `IMAGE` is `VARBINARY` on H2 and `BYTEA` on PostgreSQL.

`DBCreate` is called by the backend at startup (`BusinessContext`, after `StoreRepositoryBootstrap.initialize`, with `withReset()` when `database.reset = true`) and by the development endpoint `DevDbResetController`.

## DBReset — the seed

`DBReset.run()` deletes every row of the four data tables and of the three security tables (failed sign-ins, sessions, challenges), and inserts the reference data through the repositories (`UserRepository.BEAN`, `ProductRepository.BEAN`, `PurchaseRepository.BEAN`) and the module's `StoreDSLContext.BEAN` — so it runs after `StoreRepositoryBootstrap.initialize`. It restarts each sequence at the next free id.

| Data | Content |
|------|---------|
| Users | `admin` (John Smith, ADMIN), `jdoe` (John Doe, CUSTOMER), `jroe` (Jane Roe, CUSTOMER) — the password equals the user name |
| Products | Italian Design Coffee Maker, Wilson Ball, Thread Seal Tape, 2GB Flash Drive — images read from the classpath at `/META-INF/images/*.png` (resources of `persistence.impl`) |
| Purchases | Two purchases of `admin` |

The generated ids are exposed as public static fields (`DBReset.ADMIN_ID`, `DBReset.COFFEE_MAKER_ID`, `DBReset.ADMIN_FIRST_PURCHASE_ID`, ...), which the tests use in their assertions.

## GenerateJooqSchema — the jOOQ classes

`GenerateJooqSchema` creates an in-memory H2 database, runs `DBCreate` on it and invokes the jOOQ code generator against its `PUBLIC` schema. The output goes to `src/main/java` of `persistence.impl`, in the package `br.com.wdc.store.persistence.impl.scheme` (`Tables`, `Sequences`, `tables.EnProduct`, ...), and each generated file gets `// @formatter:off` at the top.

Run it from `fontes/` after changing the DDL:

```bash
mvn exec:java -pl br.com.wdc.store/br.com.wdc.store.scripts \
    -Dexec.mainClass="br.com.wdc.store.scripts.codegen.GenerateJooqSchema"
```

## GenerateDesignTokens and GenerateMessages — the tokens and the UI texts

`GenerateDesignTokens` reads `br.com.wdc.store.design/src/main/tokens/tokens.json` (W3C Design Tokens) and `GenerateMessages` reads `br.com.wdc.store.i18n/src/main/catalog/<language>/*.json`; each writes its generated code for every view technology (Java, Codename One's Java 8 copy, Sass, TypeScript, Dart, CSS — see the two modules' READMEs). The generated files are committed; `DesignTokensTest` and `MessagesCatalogTest` fail while they are stale.

Run them from `fontes/` after changing the tokens or a catalog:

```bash
mvn exec:java -pl br.com.wdc.store/br.com.wdc.store.scripts \
    -Dexec.mainClass="br.com.wdc.store.scripts.codegen.GenerateDesignTokens"
mvn exec:java -pl br.com.wdc.store/br.com.wdc.store.scripts \
    -Dexec.mainClass="br.com.wdc.store.scripts.codegen.GenerateMessages"
```

## GenerateOpenApi — the API's contract

`GenerateOpenApi` writes the OpenAPI document of the store's actions (the registry of `StoreApiImpls`, written by `OpenApiWriter`) to `docs/openapi.json`, at the repository's root. The file is the API's contract, committed: a change to an action — its route, its request, its answer, the errors it declares — shows there as a diff. `OpenApiSpecTest` fails while the file does not match the code; after reviewing the change, generate it again from `fontes/`:

```bash
mvn exec:java -pl br.com.wdc.store/br.com.wdc.store.scripts \
    -Dexec.mainClass="br.com.wdc.store.scripts.codegen.GenerateOpenApi"
```

## GenerateViewContract — the remote views' contract

`GenerateViewContract` reads the presentation's scopes: for each one with a `CLASS_ID`, the class id, each event a client fires with its code, the form data names it reads, their types and which are ciphered (the scope's final `Event`/`EventOf`/`EventOf2`/`EventOf3` fields, read by `DeclaredEvents`), and the scope's fields as the wire carries them (`ScopeSerializer`), with their types and the javadoc read from the sources (`SourceDocs`); the structures those fields carry (records, classes with public fields) are read the same way (`ViewContractModel`). For each scope it writes:

- an emitter, `ProductEmitter` (named after the scope without the suffix `Scope`), which a view makes once bound to itself (`readonly send = new ProductEmitter(this)`), with a sender per event, named after its field and typed by it, that sets the form data (ciphered where the scope says so) and submits the code: `this.send.onAddToCart(quantity)`; a Java emitter is made over a `ViewContract.EventSink`, which each Java client implements once over its bridge;
- the scope's state, typed: `ProductState` (TypeScript, Dart; in Java `ProductScopeContract.ProductState`), and a type per structure (`ProductInfo`, `Message`, `ScopeError`);
- the scope's `CLASS_ID`, in its emitter (`ProductEmitter.CLASS_ID`), under which a view registers; an event's code and its form data names are written inside its sender, and there are no constants for them.

It writes one file per top-level scope, with the scopes nested in it (`CartScope` holds `CartItemScope`), and one per structure, at the path of its Java package taken from the application's package (a class outside it, at its whole package): `generated/contract/presenter/restricted/cart/CartScope.ts` for React, `lib/src/generated/contract/presenter/restricted/cart/cart_scope.dart` (and `wire.dart`) for Flutter, and `<client>.contract.presenter.restricted.cart.CartScopeContract` (and `<client>.contract.ViewContract`) in Java 8 syntax for the TeaVM, SWT, Codename One and probe clients (ADRs 0043, 0051). A view imports only the files of what it draws. The files are committed; the generator writes those that changed and deletes, under each client's contract folder, those no scope makes any more, and `ViewContractTest` fails while one is stale, missing or left over. After changing a scope's events, fields or their docs, generate them again from `fontes/`:

```bash
mvn exec:java -pl br.com.wdc.store/br.com.wdc.store.scripts \
    -Dexec.mainClass="br.com.wdc.store.scripts.codegen.GenerateViewContract"
```

## Dependencies

| Artifact | Role |
|----------|------|
| `persistence.impl` | Generated jOOQ classes, `StoreDSLContext`, repositories used by `DBReset`, seed images |
| `br.com.wdc.store.api.impl` | `StoreApiImpls`, whose actions `GenerateOpenApi` documents (and, through it, `framework-api-server`'s `OpenApiWriter`) |
| `framework-jooq` | `JsonDialect` |
| `jooq-codegen` | Code generator used by `GenerateJooqSchema` |
| `h2` | Database driver (in-memory database of the generator, local database) |
| `logback-classic` | Logging |
| `br.com.wdc.store.presentation` | The scopes `GenerateViewContract` reads |
