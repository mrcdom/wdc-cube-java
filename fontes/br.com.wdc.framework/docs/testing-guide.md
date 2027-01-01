# Testing an application

This guide says what to test at each layer and shows how the Store does it: presenters on a test host, actions in the process and over REST, and the guard tests that keep generated files in step. It assumes you know the screens ([tutorial](tutorial.md)) and the actions ([actions guide](actions-guide.md)).

The Store's tests live in [`br.com.wdc.store.tests`](../../br.com.wdc.store/br.com.wdc.store.tests). They run with `cd fontes && mvn test`, on H2 in memory.

## Contents

1. [What to test at which layer](#1-what-to-test-at-which-layer)
2. [Presenters on the test host](#2-presenters-on-the-test-host)
3. [The undo probe](#3-the-undo-probe)
4. [Actions in the process and over REST](#4-actions-in-the-process-and-over-rest)
5. [Guard tests for generated files](#5-guard-tests-for-generated-files)
6. [Conformance of the remote protocol](#6-conformance-of-the-remote-protocol)
7. [Views of a TypeScript shell](#7-views-of-a-typescript-shell)

---

## 1. What to test at which layer

This section maps each kind of rule to the test that proves it.

| Layer | What it proves | How | Store example |
|---|---|---|---|
| Repositories | queries, criteria, orderings, row caps | the repository over H2, through `BaseBusinessTest` | `repository/ProductRepositoryTest` |
| Actions | who may do what, the errors answered, the answer's shape | a signed-in `UserSession`, in the process and over REST | `ProductPriceUpdateTest`, `ProductPriceUpdateRestTest` |
| Action contract | the same answer in the process and over the network | a property test, `LocalActionRunner` with `throughCodecs` | `contract/ActionContractProperties` |
| Presenters | navigation, scope contents, loads, dialogs, history | the application on a `TestHost`, events run on the scopes | `ProductImageProgressTest`, `CartRowsTest` |
| Undo of navigations | a failed navigation comes back exactly | `UndoProbe.install(app)` | `CartTimerAndListenersTest` |
| Remote host | sessions over a real WebSocket | `RemoteHostModule` on an embedded Javalin | `RemoteSessionLifecycleTest` |
| Schema | migrations on old and new databases | `DBCreate` and `MigrationRunner` on H2 | `SchemaMigrationTest` |
| Generated files | contract, texts, tokens, OpenAPI not stale | guard tests (section 5) | `ViewContractTest`, `OpenApiSpecTest` |
| Remote protocol | a host or a client speaks protocol 3 | the conformance fixtures (section 6) | the framework's `HostConformanceTest` |
| TypeScript views | a view draws its state and sends its events | a pure component over a literal state (section 7) | pattern of the Solid bridge |
| Whole page | the frontends against a running backend | Playwright, in CI | `br.com.wdc.store.docker/browser` |

Rules:

- Test a rule where it lives. Authorization is the action's: test it on the action, not through a screen.
- A presenter test runs the real actions on a real database. Stand an action in only to make it fail or wait (section 2).
- Each test starts from the seed: `BaseBusinessTest.before()` runs `DBCreate` with `withReset()`.

---

## 2. Presenters on the test host

This section shows how a presenter is tested with no view and no server ([ADR 0107](../../../docs/adr/0107-presenters-are-tested-on-a-test-host.md)).

### The test application

`framework-cube-test` gives the client of an application under test, `TestHost`. The test application extends the real one and installs it ([module README](../br.com.wdc.framework.cube.test/README.md)):

```java
public class StoreApplicationMock extends StoreApplication {

    public final TestHost host = new TestHost(this);

    private final TestViews<AbstractViewMock<?>> views = new TestViews<AbstractViewMock<?>>()
            .register(RootScope.class, s -> new RootViewMock(this, s))
            .register(LoginScope.class, s -> new LoginViewMock(this, s))
            .register(HomeScope.class, s -> new HomeViewMock(this, s))
            // ... one per scope class, segments and rows included
            .register(HomeScope.ProductsPanelScope.class, s -> new ProductsPanelViewMock(this, s));

    public StoreApplicationMock(ActionsOf actionsOf) {
        super(actionsOf);
        this.useHost(this.host);
    }

    public AbstractViewMock<?> viewOf(Scope scope) {
        return this.views.viewOf(scope);
    }
}
```

| Class | Gives |
|---|---|
| `TestHost` | the calls off the turn (at once, or held), the history, storages in memory, the client's address (`withClientAddress`), a fixed clock and locale |
| `TestViews` | the view of each scope, made by its class's factory the first time a test asks; weak on the scope |
| `TestDialogs` | the confirmation or alert on screen, answered (`answer`) or closed (`closeAlert`); another dialog, or none, fails the test |
| `TestHistory` | the entries, the current one, and each change (`PUSH`, `REPLACE`, `BACK`) |

`BasePresentationTest` makes a new `StoreApplicationMock` before each test, over the actions of the running environment, and releases it after.

### A test

A test acts as the user: it runs the events of the scopes, then reads the scopes. Calls off the turn of the actions (a `Delivery`'s call, each of its reports) run at once by default. After `hold()` they wait, in order, for the test to run them:

```java
public class ProductImageProgressTest extends BasePresentationTest {

    @Test
    public void theImageBeingSent_tellsItsStep_untilItIsSaved() throws InterruptedException {
        var productView = openProductAs("admin");
        this.app.holdOffTurn();                          // app.host.hold()
        var seen = new ArrayList<Message>();
        var file = this.app.keepClientFile("new.png", "image/png", PNG.length, () -> {
            this.app.runHeld(1);                         // the turn of the report "reading", while the image is read
            seen.add(productView.scope.imageProgress.get());
            return PNG;
        });

        productView.scope.onChangeImage.run(file);
        this.app.runHeldOffTurn(0);                      // the call: reads the image, then saves it

        assertEquals("While the image is read, the screen says so", List.of(Messages.productImageReading()), seen);
        assertNull("Saved: no step is shown", productView.scope.imageProgress.get());
        var done = (AlertScope<?>) this.app.getDialogs().current();
        assertEquals(AlertSeverity.SUCCESS, done.severity.get());
    }

    private ProductViewMock openProductAs(String userName) {
        new LoginKeys(this.app).flip();
        var rootView = this.app.getRootView();
        LoginViewMock.cast(this.app.viewOf(rootView.scope.content.get())).scope.onEnter.run(userName, userName);
        var homeView = HomeViewMock.cast(this.app.viewOf(rootView.scope.content.get()));
        homeView.getProductsPanelScope().onOpenProduct.run(DBReset.FLASH_DRIVE_2GB_ID);
        // ...
    }
}
```

| Call | Does |
|---|---|
| `host.hold()` | from now on, the calls off the turn wait |
| `host.heldCount()` | how many were held, run or not |
| `host.runHeld(i)` | runs one on the caller's thread (from inside another held call, too) |
| `host.runHeldOffTurn(i)` | runs one on a thread of its own and waits for it; what it threw is thrown to the test |
| `host.runAllHeld()` | runs those not started yet, in order, and those they hold in turn; one the test ran already is not run again |

A file the user chose is kept on the application with `app.keepClientFile(name, type, size, content)`; the presenter reads it as from any client.

A form field is typed as a view types it, `scope.title.input("x")`: the field's reaction and the form's checks run in that turn, and the test reads the mark, `scope.title.error.get()` (the framework's `FieldPropTest` and `FormChecksTest` are the model).

### Making an action fail or wait

`ActionIntercepts` (Store test code) puts a stand-in around the actions of one class; every other action runs as the environment runs it:

```java
this.intercepts.around(ProductPricesQuery.class, (action, next) -> {
    throw new ApiException(Api.Error.UNAVAILABLE);
});

cart.onBuy.run();

assertEquals(Messages.errorDatabaseOffline(), cart.error.message());
```

### The history

`host.startAt(address)` opens the application at an address, as a page opened there; `host.back()` is the browser's Back. This test is the framework's own (`TestHostTest`):

```java
app.host.startAt("notes");

new NoteKeys(app).withNoteId(1L)
        .flip();
new NoteKeys(app).withNoteId(2L)
        .flip();
app.host.back();

assertEquals(noteAddress(1), app.host.history()
        .current());
assertEquals(List.of(new Change(Step.PUSH, noteAddress(1)), new Change(Step.PUSH, noteAddress(2)),
        new Change(Step.BACK, noteAddress(1))), app.host.history()
                .changes());
```

### Clock and locale

`TestHost` fixes the application's clock at `TestHost.NOW` (2026-01-15T12:00:00Z) and its client at `TestHost.LOCALE` (`en-US`, UTC). The clock's zone is always the client's: a test that sets another locale keeps the same instant in that locale's zone. The actions run in the process read the same values through their `ApiContext`: they run at the application's clock ([ADR 0128](../../../docs/adr/0128-the-actions-a-presentation-runs-in-its-process-run-at-its-clock.md)). A test whose data are anchored on the real day sets `app.setClock(null)`. A test that needs others sets them on the application: `app.setClock(clock)` (the Store's `MutableClock` moves by hand) and `app.setClientLocale(new ClientLocale("pt-BR", "America/Sao_Paulo"))`.

Rules:

- A screen a client could not be sent fails its test: `TestHost` writes the scopes on show as the remote host does, when a navigation is accepted and after each action, and the failure names the prop (`CustomerScope.tabs cannot be written: …`).
- One test application per application, made with a `TestHost` installed in its constructor.
- Run events through the scope (`scope.onX.run(...)`), as a view would; never call the presenter's methods. A test that sends an event's form data (`scope.dispatch(code, formData)`) sends a ciphered value (`FormParam.ciphered`) as the host its application installed reads it: the `TestHost` made with a decipher (`new TestHost(app, decipher)`) applies it, the one made without takes the value as it came.
- Hold the calls off the turn only in tests about their order; otherwise let them run at once.
- Release the application after each test (`app.release()`).

---

## 3. The undo probe

This section shows how to prove that every navigation could be undone, on the normal path ([ADR 0037](../../../docs/adr/0037-a-failed-navigation-is-undone-not-walked-back.md), [ADR 0039](../../../docs/adr/0039-what-a-failed-navigation-cannot-undo-waits-for-its-commit.md)).

`UndoProbe.install(app)` (`framework-cube`) makes each navigation run first as a trial that fails just before its commit. The probe pictures the presenters' state before and after, and records what did not come back: a private field changed in `applyParameters`, a value changed inside a prop, a timer started outside `afterCommit`. Then the navigation runs for real. The trial publishes no address, so the history is the one without the probe ([ADR 0168](../../../docs/adr/0168-a-failed-navigation-leaves-a-load-on-its-way.md)).

```java
var probe = UndoProbe.install(this.app);
var cartView = addToCart(homeView, DBReset.WILSON_BALL_ID, CartManager.MAX_QUANTITY + 1);
probe.uninstall();

assertEquals("one timer, for the navigation accepted", List.of(false), timers.removed);
```

| Call | Does |
|---|---|
| `probe.assertUndoable()` | fails, listing each difference, when any navigation did not come back |
| `probe.differences()` | the differences, one line each |
| `probe.navigationsProbed()` | how many navigations were tried |
| `probe.stopAt(types...)` | compares objects of these types by identity (services, clients, caches) |
| `probe.watch(name, root)` | pictures state outside the presenters that a navigation changes |
| `probe.uninstall()` | takes the probe off |

Rules:

- Each navigation runs twice under the probe: what it does outside the props (a server call, a fault armed once) happens twice.
- A kept prop (`keptProp`) is left out of the picture: a failure keeps it on purpose.
- Never in production: the probe reads private fields by reflection.

---

## 4. Actions in the process and over REST

This section shows how the Store runs the same action tests both ways, so the contract is proved where the presenters call it.

### The two environments

| Base | Actions run | Use for |
|---|---|---|
| `BaseBusinessTest` | in the process (`StoreApiImpls.start`) | repository, action and presenter tests |
| `TestEnvironment(Mode.LOCAL)` | in the process, as a `@ClassRule` | tests that need the environment's scheduler or registry |
| `TestEnvironment(Mode.REST)` | over HTTP to an embedded Javalin, as teavm.web calls them | REST tests: status codes, headers, idempotent writes, tasks |

Both bring up the same pieces a host does: a scheduler, the DataSource, `StoreRepositoryBootstrap.initialize`, the sign-in with `TestEnvironment.JWT_SECRET`, and the actions. In REST mode the server side is the backend's, trimmed:

```java
registry = StoreApiImpls.registry(token -> {
    var service = AuthenticationService.BEAN.get();
    return service == null ? null : service.resolveToken(token);
});
var tasks = new ApiTasks(executor);
cleanUp.push(tasks::close);
var dispatcher = new ApiDispatcher(registry, tasks);
javalin = Javalin.create(config -> {
    ClientAddress.install(config, trustedProxies);
    JavalinApiRoutes.configure(config, "", registry, dispatcher);
}).start("127.0.0.1", 0);
actionsOf = this::restActions;      // new HttpActionRunner(new JdkApiTransport(URI.create(baseUrl() + "/api")), session)
```

`TestEnvironment.actions(session)` answers the runner of whichever environment runs, so the same client code works in both.

### In the process

```java
public class ProductPriceUpdateTest extends BaseBusinessTest {

    private static UserSession signIn(String userName) {
        var session = new UserSession(TestEnvironment::actions);
        session.signIn(userName, userName);
        return session;
    }

    @Test
    public void aCustomer_isForbidden_andThePriceStays() {
        var customer = signIn("jdoe");

        var refused = assertThrows(ApiException.class, () -> customer.actions().run(new ProductPriceUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withPrice(0.01)));

        assertTrue(refused.code(), refused.is(Api.Error.FORBIDDEN));
    }
}
```

That a refusal opens no transaction is read off the module's transactions, which count the ones they begin (`TransactionServiceImpl.transactionsBegun()`; a block that joins the current one begins none). The Store's `NoTransactionForARefusalTest` takes the count after signing in, then runs the refused write:

```java
var before = ((TransactionServiceImpl) StoreTransactions.BEAN.get()).transactionsBegun();
assertThrows(ApiException.class, () -> customer.actions().run(priceChange()));
assertEquals(before, ((TransactionServiceImpl) StoreTransactions.BEAN.get()).transactionsBegun());
```

One test holds the rule for every implementation at once: `ImplementationChecks` makes each implementation of the started registry as the invoker makes it (a public action's with no user; any other's with a user who holds no role and with one who holds every role the application gives), and fails, naming the action, when one touches the database or fails otherwise than by refusing ([ADR 0164](../../../docs/adr/0164-every-implementation-is-made-without-the-database-in-a-test.md)). What reaches the database is the transactions begun and the connections statements asked for:

```java
var transactions = (TransactionServiceImpl) StoreTransactions.BEAN.get();
var connections = (TransactionAwareConnectionProvider) StoreDSLContext.BEAN.get()
        .configuration()
        .connectionProvider();

ImplementationChecks.assertMadeWithoutTheDatabase(StoreApiImpls.REGISTRY.get(),
        Role.names(EnumSet.allOf(Role.class)),
        () -> transactions.transactionsBegun() + connections.connectionsAcquired());
```

### Over REST

`RestSession.signIn(login)` signs in with SCRAM through the environment's runner and keeps the session; the seed's passwords are the logins.

```java
public class ProductPriceUpdateRestTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    @Test
    public void aCustomer_isForbidden() {
        var customer = RestSession.signIn("jdoe");

        var refused = assertThrows(ApiException.class, () -> customer.actions().run(new ProductPriceUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withPrice(0.01)));

        assertTrue(refused.code(), refused.is(Api.Error.FORBIDDEN));
        assertEquals(403, refused.error().status());
    }
}
```

### Both at once

`ActionContractProperties` (jqwik) runs random actions over the network and in the process, and fails when the two answer differently. The process side is a `LocalActionRunner` with `throughCodecs` set, so the action and its answer go through the contract's codecs as over REST:

```java
env = new TestEnvironment(TestEnvironment.Mode.REST);
env.start();
env.resetDatabase();
session = new UserSession(env::restActions);
session.signIn("jdoe", "jdoe");
rest = env.restActions(session);
local = new LocalActionRunner(env.registry()
        .invoker(), session, true);
```

Rules:

- Test every rule of an action in the process; add a REST test for what only HTTP shows (status, headers, `X-Request-Id`, tasks).
- Sign in per user and test each role the action declares, and one it does not.
- No session is an expired one: `TestEnvironment.actions(ApiSession.ANONYMOUS)` gets `SESSION_EXPIRED` on an action that is not public.

---

## 5. Guard tests for generated files

This section lists the tests that fail when a committed generated file no longer matches its source, and how to fix each.

The generated files are committed. `StoreCodegen` (in `br.com.wdc.store.scripts`) configures the framework's generators (`framework-codegen`), and a guard test compares what they would write with what is there.

| Test | Fails when | Fix |
|---|---|---|
| `ViewContractTest` | a scope changed its events, values, fields or class id; a contract file is missing or left over | `StoreCodegen contract` |
| `MessagesCatalogTest` | the catalog (`br.com.wdc.store.i18n/src/main/catalog`) changed, or a language lacks a key or a placeholder | `StoreCodegen messages`; add the key to every language |
| `DesignTokensTest` | `tokens.json` (`br.com.wdc.store.design/src/main/tokens`) changed | `StoreCodegen tokens` |
| `OpenApiSpecTest` | an action's contract changed, so `docs/openapi.json` differs | `StoreCodegen openapi` |
| `PlaceKeysTest` | a keys class is not in `StoreApplication.PLACES`, two share a prefix, or the class tree is not the place tree (`PlaceKeysCheck`) | fix the keys class or the list; nothing to generate |

Run from `fontes/`, naming the generators wanted (`contract`, `messages`, `tokens`, `openapi`, `jooq`), or none for all but `jooq`:

```bash
mvn exec:java -pl br.com.wdc.store/br.com.wdc.store.scripts \
    -Dexec.mainClass="br.com.wdc.store.scripts.codegen.StoreCodegen" -Dexec.args="contract openapi"
```

Then commit what it wrote, with the change that made it stale.

Rules:

- Never edit a generated file by hand: the next run overwrites it, and the guard test fails until then.
- A change to the API is accepted by generating `docs/openapi.json` again; review its diff as part of the change.
- `jooq` regenerates the jOOQ classes from the schema `DBCreate` makes; no guard test checks it.

---

## 6. Conformance of the remote protocol

The remote protocol has fixtures any host or client runs to show it speaks version 3: JSON scripts of messages in [`br.com.wdc.framework.cube.remote/conformance`](../br.com.wdc.framework.cube.remote/conformance/README.md), `host/` for a host and `client/` for a client. The framework runs them on its host (`HostConformanceTest`, over a `ConformanceApplication`) and on every client bridge (TypeScript, Solid, Flutter, Java, TeaVM). An application that only uses the framework's bridges needs none of its own; a new client or host runs both folders.

---

## 7. Views of a TypeScript shell

This section shows how to test a view with no bridge, no host and no socket.

Split the view in two. The pure component takes its state and its events as props. A one-line binding, the only code that knows the bridge, is what the shell registers. The state type and the emitter come from the generated contract, so a test that sets a field the scope no longer has fails to type-check.

```tsx
import bridge, { type ViewProps } from "wdc-cube-java-remote-bridge-react"
import { CartItemEmitter, type CartItemState } from "@root/generated/contract/presenter/restricted/cart/CartScope"

type CartItemEvents = Pick<CartItemEmitter, "onRemove" | "onModifyQuantity">

export function CartItem(props: { scope: CartItemState; send: CartItemEvents }) {
  return (
    <div>
      <span>{props.scope.name}</span>
      <button onClick={() => props.send.onRemove()}>Remove</button>
    </div>
  )
}

// what the shell registers
export function CartItemView(props: ViewProps) {
  const { scope, send } = bridge.bindView(props, CartItemEmitter)
  return <CartItem scope={scope} send={send} />
}
```

The test draws the pure component over a literal state and records what it sends (Vitest with a DOM environment, such as happy-dom):

```tsx
import { act } from "react"
import { createRoot } from "react-dom/client"

test("Remove sends onRemove", () => {
  const sent: string[] = []
  const send = { onRemove: () => sent.push("onRemove"), onModifyQuantity: () => undefined }
  const scope: CartItemState = { name: "Wilson ball", quantity: 1 }
  act(() => createRoot(document.body.appendChild(document.createElement("div"))).render(
    <CartItem scope={scope} send={send} />))

  document.querySelector("button")!.click()
  expect(sent).toEqual(["onRemove"])
})
```

What the binding adds (the store, the form data, the ciphering) is the bridge's, and the bridge's own tests cover it. The [Solid bridge README](../br.com.wdc.framework.cube.remote/remote.bridge.solid/README.md#testing-a-shells-views) shows the same pattern for Solid.

Rules:

- A view's logic goes in the pure component; the binding stays one line.
- The test state is the generated `XxxState` type, never `any`.
- A view's texts come from the catalog; the Store's React shell tests the generated texts and formats in `test/i18n.test.mjs` (`pnpm test`, Node's test runner).
- A view's classes come from its module's sel; `test/selectors.test.mjs` checks that each Sass sheet and its sel name the same classes and that no source writes a class in a string.

See also: [the hosting guide](hosting-guide.md) (what the test environment mirrors), [the security guide](security-guide.md#35-test-both-ways) (testing authorization both ways), [the `cube.test` README](../br.com.wdc.framework.cube.test/README.md).
