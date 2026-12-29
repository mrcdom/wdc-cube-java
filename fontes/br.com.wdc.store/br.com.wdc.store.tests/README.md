# br.com.wdc.store.tests

The **automated tests** module of the WDC Store application. It contains tests that exercise everything from the repositories and the actions to complete workflows in the presentation layer, with no browser; the REST tests start an embedded HTTP server.

## Structure

```mermaid
graph TD
    root["test/"]

    root --> repository["repository/ — CRUD tests"]
    repository --> AbstractTests["Abstract*RepositoryTest (bases)<br/><small>Product, Purchase, PurchaseItem, User</small>"]
    repository --> LocalTests["*RepositoryTest<br/><small>jOOQ repositories (H2)</small>"]
    repository --> SetTest["ProjectionSetTest<br/><small>A 1:N relation held in a Set</small>"]

    root --> LoginTest["StoreLoginTest.java<br/><small>Login flow</small>"]
    root --> ActionTest["StoreActionTest.java<br/><small>The actions, in the process</small>"]
    root --> WorkflowTest["StoreWorkflowTest.java<br/><small>Complete workflow (presentation)</small>"]
    root --> PlaceKeys["PlaceKeysTest.java<br/><small>Place keys and intents</small>"]
    root --> CartRestore["CartRestoreTest.java<br/><small>Cart kept in the session scope and restored on reload</small>"]
    root --> RoleTestN["RoleTest.java<br/><small>Parsing the roles</small>"]
    root --> Wire["RelationKeyProjectionTest,<br/>OpenApiSpecTest, OpenApiPathsServedTest,<br/>ApiErrorTextsTest, UnreadRequestBodyTest<br/><small>Projections, the API's contract and its error texts</small>"]
    root --> Tx["TransactionServiceJtaTest,<br/>AfterCommitTest, IdempotentWritesRestTest<br/><small>Transactions (JTA, after the commit); a write once per call</small>"]
    root --> SignIn["LoginSecurityRestTest, LoginThrottleTest,<br/>PasswordMigrationTest, SessionsAcrossInstancesTest,<br/>SessionRenewalRestTest, AuthAddressLimitRestTest,<br/>RemoteViewFollowsTheUserTest<br/><small>SCRAM sign-in, limits, sessions in the database across instances, a remote view following its user</small>"]
    root --> Images["ProductImageUpdateTest, ProductImageTaskRestTest,<br/>ProductImageProgressTest, ProductImageChangesTest<br/><small>Product images: the update and its steps, in the process and over REST; changes told after the commit</small>"]
    root --> Generated["MessagesCatalogTest, DesignTokensTest<br/><small>The UI texts and the design tokens: catalogs and generated code in step</small>"]
    root --> Sql["CollectionSliceSqlTest, CollectionCapTest,<br/>DefaultOrderingTest, OptionalFieldsTest,<br/>SignInStatementsTest<br/><small>The SQL the repositories send: slices, caps, orderings, the statements of a sign-in</small>"]
    root --> Schema["SchemaMigrationTest, SeedOverConnectionTest,<br/>DatabaseResetTablesTest<br/><small>The schema's migrations and the seed</small>"]
    root --> Misc["ApiResponseHeadersTest, StoreConfigTest<br/><small>REST headers, the work directory</small>"]

    root --> contract["contract/ — ActionContractProperties<br/><small>Local × REST agreement of the actions</small>"]
    root --> util["util/ — bases and helpers<br/><small>ResetDatabaseRule, RestSession, Statements (counts the statements of a unit of work), MutableClock</small>"]

    root --> hostile["hostile/ — hostile input properties"]
    root --> fault["fault/ — fault injection properties<br/><small>FaultProxy, FaultyDataSource</small>"]

    root --> mock["mock/"]
    mock --> AppMock["StoreApplicationMock.java"]
    mock --> viewimpl["viewimpl/ — View mocks"]
    viewimpl --> AbstractVM["AbstractViewMock (base)"]
    viewimpl --> ViewMocks["Root, Login, Home, Cart,<br/>Product, ProductsPanel,<br/>PurchasesPanel, Receipt"]

    root --> util["util/ — Test setup"]
    util --> BaseBusiness["BaseBusinessTest<br/><small>H2 in-memory + jOOQ repos</small>"]
    util --> RestSession["RestSession<br/><small>A signed-in client of the actions over REST</small>"]
    util --> BasePresentation["BasePresentationTest<br/><small>+ ApplicationMock</small>"]
    util --> Rules["ResetDatabaseRule, TestEnvironment"]
    util --> Executors["ScheduledExecutorForTest*<br/><small>Sync/Async/Delayed</small>"]
    util --> Channel["RemoteChannelListener, HostErrorLog<br/><small>A remote channel client's side; the host's ERROR lines</small>"]
```

## Approach

### Repository tests (`repository/`)

The repository tests follow an **Abstract → Concrete** hierarchy:

- **`Abstract*RepositoryTest`** — defines all test scenarios (insert, update, delete, fetch, projections, pagination, criteria, edge cases)
- **`*RepositoryTest`** — extends the abstract class using the jOOQ repositories (`TestEnvironment` in `LOCAL` mode, H2 in-memory); `UserRepositoryTest` also tests the translation of the alternative groups (`anyOf`).

Covered scenarios:

- **Projections** (`PV`, by static import of `ProjectionValues.PV`) to verify that only the requested fields are returned
- **Filter criteria** (`Criterion` operators by ID, by specific fields, by FK)
- **Pagination** (`fetch(criteria, offset, limit)`, `fetchPage`, which answers the last page for one past it, `fetchAndCount` in one statement) and **ordering** (the `OrderBy` entries, e.g.: `NEWEST_FIRST`, `NAME_A_TO_Z`)
- **Edge cases**: nonexistent IDs, delete with no results, FK constraints

Each test starts from a clean database with seed data (`ResetDatabaseRule` → `DBCreate` with reset), guaranteeing determinism.

| Base class | Repository | Tests | Implementations |
|---|---|---|---|
| `AbstractUserRepositoryTest` | `UserRepository` | 32 | jOOQ |
| `AbstractProductRepositoryTest` | `ProductRepository` + `fetchImage` | 50 | jOOQ |
| `AbstractPurchaseRepositoryTest` | `PurchaseRepository` | 44 | jOOQ |
| `AbstractPurchaseItemRepositoryTest` | `PurchaseItemRepository` | 35 | jOOQ |

### Hostile input (`hostile/`)

The surfaces a client other than this project's can reach, sent what no client of this project writes (`HostileJson`: the API's own field names with values of any type, deep nesting, text that is no JSON):

- `AuthHostileInputProperties` — the sign-in actions with hostile bodies (the per-address limit off, so no call stops at a 429), and forged tokens: never a 5xx, and a forged token never reads anything;
- `RemoteHostileInputProperties` — the remote channel after a real handshake, signed in or not: request ids of any type, events for the views the host sent and for made-up ones, codes out of range, formData of any shape (values ciphered with the connection's key too), messages that are no object or no JSON. The session must still answer a valid navigation, and the host must log no error — it watches both SLF4J and the framework `Log`'s own output.

### Fault injection (`fault/`)

What a network and a database lose, injected where the code under test cannot tell it from the real thing:

- `DatabaseFaultProperties` — writes in-process with `FaultyDataSource` failing one JDBC operation (getting a connection, switching autocommit, preparing, running, committing, rolling back): what returned committed all of its writes, what failed committed none, a `requiresNew` block stands on its own, and no connection is left borrowed, no transaction left bound to the thread;
- `RemoteChannelFaultProperties` — a signed-in user opens a product, adds it to the cart and buys it over the remote channel while the connection drops right after a step is sent, at once or a moment later; the client reconnects to the same session and sends the step again, with the same request id, as the browser does. Each step takes effect once (one purchase, with the quantity asked), each step's view comes, and the host logs no error.

### Mutation testing (`mutation.sh`)

Not part of the build: what the tests would not notice. `./mutation.sh` runs PIT with the tests of this module and of each framework and store module, mutating the classes every one of those modules compiled (the Maven plugin's cross-module support stops at a groupId); `./mutation.sh 'br.com.wdc.framework.jooq.*'` narrows it to a few. It needs a `mvn install` of `fontes/` first, takes about ten minutes for everything, and writes `target/pit-reports/index.html` and `mutations.csv`. Generated code (the jOOQ schema, the UI texts, the design tokens) and the randomized properties (`*Properties`, whose samples would kill a mutant one run and not the next) stay out. A surviving mutant is either a test to write, a defect, or a change nobody can observe — the last kind is most of them.

### Action tests (`StoreActionTest`)

They call the store's actions in the same process (`ProductQuery`, `ProductListQuery`, `ReceiptQuery`, `PurchasesPageQuery`, `PurchaseCreate`...), signed in as a user of the seed (`DBReset`) over an in-memory H2 database: what a presenter gets from each one, for the user of its session, and what it is refused. The `*RestTest` classes call the same actions over HTTP (`TestEnvironment` in `REST` mode).

### Presentation tests (`StoreLoginTest`, `StoreWorkflowTest`)

They simulate user interaction **at the presentation level** using view mocks. Each view mock exposes the `scope` it draws, making it possible to:

1. Fire the scope's actions as the user would (e.g.: `loginView.scope.onEnter.run("admin", "admin")`)
2. Inspect the resulting scope (e.g.: `homeView.scope.error.code()`)
3. Navigate between screens, verifying transitions (e.g.: login → home → product → cart → receipt)

#### Example: complete purchase workflow

```java
public class StoreWorkflowTest extends BasePresentationTest {

    @Test
    public void testBuyProduct() {
        new LoginKeys(this.app).flip();
        var rootView = this.app.getRootView();

        // Sign in
        var loginView = LoginViewMock.cast(this.app.viewOf(rootView.scope.content.get()));
        loginView.scope.onEnter.run("admin", "admin");

        // Navigate to the product (the action belongs to the home's products panel)
        var homeView = HomeViewMock.cast(this.app.viewOf(rootView.scope.content.get()));
        homeView.getProductsPanelScope().onOpenProduct.run(DBReset.FLASH_DRIVE_2GB_ID);

        // Add to cart
        var productView = ProductViewMock.cast(this.app.viewOf(homeView.scope.content.get()));
        productView.scope.onAddToCart.run(1);

        // Check out
        var cartView = CartViewMock.cast(this.app.viewOf(homeView.scope.content.get()));
        cartView.scope.onBuy.run();

        // Verify the receipt
        var receiptView = ReceiptViewMock.cast(this.app.viewOf(homeView.scope.content.get()));
        Assert.assertNotNull(receiptView.scope.receipt.get());
    }
}
```

The full test (`testBuyProduct`) navigates through **5 screens** (login → home → product → cart → receipt), exercising real presenters, real actions and real repositories — only the views are mocks.

## Test infrastructure

### `BaseBusinessTest`

- Creates an Agroal pool over an in-memory H2 database (`jdbc:h2:mem:wedocode-store`)
- Configures `StoreConfig` directories, `ScheduledExecutor.BEAN`, `CryptoProvider.BEAN` and `StoreRepositoryBootstrap.initialize(...)` (jOOQ `DSLContext`, repository `BEAN`s, `StoreTransactions.BEAN`), and starts the actions in the process (`StoreApiImpls.start`)
- In each test's `@Before`, runs `DBCreate` with reset (a clean database for every test)

### `TestEnvironment` and `ResetDatabaseRule`

`TestEnvironment` is a JUnit `@ClassRule`, a host like the others: the database, the authentication service (signing sessions with a secret of its own) and the store's actions. In `LOCAL` mode the actions run in the process, as where the presenters run on the server; in `REST` mode an embedded Javalin publishes them (`JavalinApiRoutes`), and the actions run in the test go over HTTP to it (`HttpActionRunner`), as from teavm.web; `TestEnvironment.actions(session)` gives a client the runner of the environment that runs (in the process when none does), which `UserSession` and `StoreApplicationMock` take. The repositories are the server's in both modes: what a test arranges and checks directly. `withDataSource(...)` hands the repositories and the transactions a decorator of the pool in its place (the fault properties' `FaultyDataSource`); `withAuthRequestsPerMinute(...)` sets the per-address limit of the sign-in actions. A test signs in with `RestSession.signIn(userName)`, which gives it a session to call the actions with. `ResetDatabaseRule` resets the database before each test.

### `BasePresentationTest`

Extends `BaseBusinessTest` and instantiates `StoreApplicationMock` over the test's `ActionIntercepts` (`intercepts.around(PurchaseCreate.class, (action, next) -> ...)`: what the test puts around an action of that application — a lost answer, a held load — leaving every other application untouched), the tests' rendering technology: its own catalog with one view mock per scope class (`CartScope.class, (app, s) -> new CartViewMock(app, (CartScope) s)`) and `viewOf(scope)`, which makes the mock the first time it is asked for and keeps it while the scope is alive (weakly, by scope). `getRootView()` returns the root scope's view (`viewOf(getRootPresenter().scope)`); the others are obtained with `app.viewOf(...)` on the scope the parent holds (`scope.content.get()`).

### View mocks

Each mock (`LoginViewMock`, `CartViewMock`, `CartItemViewMock`, etc.) extends `AbstractViewMock<S extends Scope>`, is constructed with `(app, scope)` (`new CartViewMock(app, scope)`) and exposes:
- `scope` — the scope the view draws (reading its values and firing the actions, as the user would)
- `app` — the `StoreApplicationMock`, for requesting the views of inner scopes (`app.viewOf(...)`)
- `cast(Object)` — static method to get the mock with a type assertion

## Dependencies

- `persistence.impl` — real jOOQ repositories
- `br.com.wdc.store.presentation` — real presenters
- `br.com.wdc.store.scripts` — `DBCreate` / `DBReset` for database setup
- `br.com.wdc.store.api.impl` — the actions' implementations, run in the process or published over REST (`framework-api-server`)
- Agroal + Narayana — connection pool and JTA (JTA tests)
- H2 Database — in-memory database
- Javalin — embedded HTTP server for the REST tests
- JUnit 4 — test framework
- Logback — logging in the tests
