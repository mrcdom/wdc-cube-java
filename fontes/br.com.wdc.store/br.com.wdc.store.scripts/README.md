# br.com.wdc.store.scripts

The module that holds the WDC Store **database schema**: the DDL that creates it, the reference data (seed) that fills it, and the generator that derives the jOOQ classes of `persistence.impl` from that DDL.

## Structure

```mermaid
graph TD
    root["br.com.wdc.store.scripts"]
    root --> sgbd["sgbd/"]
    sgbd --> DBCreate["DBCreate.java<br/><small>Creates the missing tables, sequences and indexes</small>"]
    sgbd --> Runner["MigrationRunner.java, Migration*.java<br/><small>The migrations, each step once, recorded in EN_MIGRATION_LOG</small>"]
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
2. creates the migration log, `EN_MIGRATION_LOG` with `SQ_MIGRATION_LOG`, when there is none;
3. creates each data table that does not exist yet — `EN_USER`, `EN_PRODUCT`, `EN_PURCHASE`, `EN_PURCHASEITEM` — with its sequence (`SQ_USER`, `SQ_PRODUCT`, `SQ_PURCHASE`, `SQ_PURCHASEITEM`) and its indexes;
4. creates each security table that does not exist yet, without seeding: `EN_LOGIN_FAILURE` (failed sign-ins per account), `EN_USER_SESSION` (the users' sessions), `EN_AUTH_NONCE` (the sign-in challenges in flight) and `EN_PERSISTENT_LOGIN` (the digests of the persistent sign-ins);
5. runs the migration steps the log does not hold (`MigrationRunner`, below);
6. runs `DBReset` when it created any data table or `withReset()` was requested — unless `withSkipReset()` was called. The seed comes after the migrations: it already writes in the current format.

A table is created as it is now, with every foreign key: `EN_PURCHASE` and `EN_PURCHASEITEM` refer to the user, the product and the purchase; `EN_USER_SESSION` and `EN_PERSISTENT_LOGIN` refer to the user (`FK_USER_SESSION_USER`, `FK_PERSISTENT_LOGIN_USER`), with no action on delete — `UserRepositoryImpl.delete` ends the user's sessions and removes their rows and the persistent sign-ins before the user. `EN_AUTH_NONCE` and `EN_LOGIN_FAILURE` are kept by login, which may name no user, and refer to none.

### Migrations

A database made before a change of the schema is brought to it by a migration: a class of `sgbd` implementing `Migration`, named `MigrationNNNNWhatItDoes`, whose `steps()` lists its steps in order, each a name and what it does. `DBCreate.migrations()` lists the migrations in the order they run. `MigrationRunner` runs each step the log does not hold and records it in `EN_MIGRATION_LOG` (`ID`, `SCRIPT_NAME` — the migration —, `STEP_NAME`, `EXECUTED_AT` in UTC; a step is recorded once, `UK_MIGRATION_LOG_STEP`). A started database runs only what is new, without looking at its schema again (ADR 0062).

- **A step and its record are one transaction**: a step that fails leaves nothing recorded and runs again on the next start; on H2 a statement that changes the schema commits by itself, so what a step changes in the data is what is undone there.
- **One runner at a time**: a lock in the JVM, and on PostgreSQL a lock on the log until the step commits; the second instance to start finds the step recorded.
- **A step finds out whether there is anything for it to do.** The migrations also run on a database `DBCreate` has just made, which is already their result: each step changes nothing there, and is recorded.

| Migration | What it brings |
|-----------|----------------|
| `Migration0001Baseline` | The schema as it was when the log came in. A database made before the log may be of any earlier version: its one step makes what it lacks — the passwords stored as MD5 digests become SCRAM-SHA-256 verifiers of the same password (the column widened if needed; a value that is neither is left, with a warning), the login key unique whatever the case (a start with two logins that are the same one stops, naming them, changing nothing), `EN_PRODUCT.NAME` compared as written on H2, an index on each foreign key, the session's login as wide as the user's, `EN_PURCHASE.CHECKOUT_ID` unique per user (ADR 0052), `CUSTOMER` as the default role |
| `Migration0002SessionWithoutKeyPair` | `EN_USER_SESSION` without `PUBLIC_KEY` and `PRIVATE_KEY`: a session holds no key pair (ADR 0059); the sessions stay |
| `Migration0003UserForeignKeys` | `EN_USER_SESSION` and `EN_PERSISTENT_LOGIN` refer to `EN_USER`; the rows of users no longer there are removed first |
| `Migration0004LoginKeyWidth` | `EN_USER.USERNAME_KEY` is 510 wide, twice the login's: lower case can be longer than the text it comes from |
| `Migration0005NonceWidth` | `EN_AUTH_NONCE.NONCE` is 64 wide: the nonce is 24 random bytes in Base64 URL, 32 characters |

A new change of the schema: change the table's DDL in `DBCreate`, write the migration that brings an existing database to the same result and add it at the end of `migrations()`, and regenerate the jOOQ classes.

Each index sits next to its table with a comment naming the `OrderBy` of the criteria it serves (e.g. `IX_PRODUCT_PRICE` for `CHEAPEST_FIRST` and `MOST_EXPENSIVE_FIRST`): a new ordering comes in together with the index that supports it.

Column types that differ between the databases are chosen per dialect: in `EN_PRODUCT`, `NAME` is `VARCHAR` on H2 and `TEXT` on PostgreSQL — compared as written on both, a search that ignores case says so (`ilike`, `containing`) — and `IMAGE` is `VARBINARY` on H2 and `BYTEA` on PostgreSQL.

`DBCreate` is called by the backend at startup (`BusinessContext`, after `StoreRepositoryBootstrap.initialize`, with `withReset()` when `database.reset = true`) and by the development endpoint `DevDbResetController`.

## DBReset — the seed

`DBReset.run(connection, dialect)` (which `DBCreate` calls with its own connection) deletes every row of the four data tables and of the four security tables (failed sign-ins, sessions, challenges, persistent sign-ins) — what refers to a row before the row; the migration log stays —, and inserts the reference data through the Store's repositories made over that connection (`StoreRepositoryBootstrap.overConnection`), so the rows pass the same rules as the application's and land in the database `DBCreate` was given, whatever database the module is bound to. The emptying and the sequences are SQL; each sequence restarts at the next free id, and the seeded purchases keep the price paid back then.

| Data | Content |
|------|---------|
| Users | `admin` (John Smith, ADMIN), `jdoe` (John Doe, CUSTOMER), `jroe` (Jane Roe, CUSTOMER) — the password equals the user name |
| Products | Italian Design Coffee Maker, Wilson Ball, Thread Seal Tape, 2GB Flash Drive — images read from the classpath at `/META-INF/images/*.png` (resources of `persistence.impl`) |
| Purchases | Two purchases of `admin` |

The generated ids are exposed as public static fields (`DBReset.ADMIN_ID`, `DBReset.COFFEE_MAKER_ID`, `DBReset.ADMIN_FIRST_PURCHASE_ID`, ...), which the tests use in their assertions.

## GenerateJooqSchema — the jOOQ classes

`GenerateJooqSchema` creates an in-memory H2 database, runs `DBCreate` on it and invokes the jOOQ code generator against its `PUBLIC` schema, leaving out the migration log (`EN_MIGRATION_LOG`, `SQ_MIGRATION_LOG`: the scripts' own, which `MigrationRunner` names itself). The classes carry no keys, so a constraint added or changed does not change them. The output goes to `src/main/java` of `persistence.impl`, in the package `br.com.wdc.store.persistence.impl.scheme` (`Tables`, `Sequences`, `tables.EnProduct`, ...), and each generated file gets `// @formatter:off` at the top.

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

- an emitter, `ProductEmitter` (named after the scope without the suffix `Scope`), which the bridge makes once for each view and binds to it (`send`), with a sender per event, named after its field and typed by it, that sets the form data (ciphered where the scope says so) and submits the code: `this.send.onAddToCart(quantity)`; a Java emitter is made over a `ViewContract.EventSink`, which each Java client implements once over its bridge;
- the scope's state, typed: `ProductState` (TypeScript, Dart; in Java `ProductScopeContract.ProductState`), and a type per structure (`ProductInfo`, `Message`, `ScopeError`);
- the scope's `CLASS_ID`, in its emitter (`ProductEmitter.CLASS_ID`), and in TypeScript the type of its state (`declare readonly state: ProductState`, no value): a view registers under the emitter (`bridge.register(ProductEmitter, ProductView)`) and is bound with it (`bridge.bindView(props, ProductEmitter)`, or a `BaseViewClass<ProductEmitter>`), which gives it its state and its events; an event's code and its form data names are written inside its sender, and there are no constants for them.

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
