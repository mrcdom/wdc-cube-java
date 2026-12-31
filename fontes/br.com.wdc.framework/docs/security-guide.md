# Securing an Application with the WDC Framework

A practical guide for developers who build on the framework: how to authenticate users, how to decide who may take each action your presenters call, and what to take care of where the presenters run on the server. You need no knowledge of the framework's internals; the examples come from **WDC Store**, the sample application of this repository, and, where an application brings a users table of its own (section 2), from a pet shop built on the framework.

> Looking for the reasoning behind the design, the threat model and the known limitations? See [Security Architecture](../../../docs/security-architecture.md).

## Contents

1. [What the framework gives you, and what you write](#1-what-the-framework-gives-you-and-what-you-write)
2. [Authentication](#2-authentication)
3. [Authorizing your actions](#3-authorizing-your-actions)
4. [Criteria: alternative groups and searches](#4-criteria-alternative-groups-and-searches)
5. [Hosts where the presenters run on the server](#5-hosts-where-the-presenters-run-on-the-server)
6. [Checklist](#6-checklist)

---

## 1. What the framework gives you, and what you write

| Concern | The framework gives you (`framework-domain`, `framework-api`, `framework-api-server`, `framework-jooq`, `framework-cube-remote`) | You write |
|---------|--------------------------------------------------------------------------------------|-----------|
| Who the requester is | `SecurityContext` (user id, name, **role names**), resolved by `ApiInvoker` for each call of an action | The `ApiAuthenticator` that resolves an access token to its user (WDC Store's calls `AuthenticationService.resolveToken`) |
| Logging in | `Scram`/`ScramVerifier` (SCRAM-SHA-256), `PasswordUtil`, `CryptoProvider` (`framework-api`, both sides); `PasswordVerifiers` (`framework-api`, the server); the `AuthenticationService` contract (`framework-domain`) | The implementation: users, sessions, tokens, limits on guessing; the sign-in actions |
| Who may take each action | `markPublic()` in the action's contract, `ApiContext.requireUser()`, `ApiException` with your `ApiError` items; a session required before the request is read | The rule of each action, in its implementation |
| Disjunctions in queries | `Criteria.anyOf`, `CriterionTranslator.anyOf` / `translateAny` | One line in each repository |
| Remote presentation channel | Signed session ids, handshake, encryption of sensitive values, signed navigation, the `Origin` checked before the upgrade, limits per client address | Production keys, TLS (`requireTls`), the allowed origins, and scoping the ids your presenters receive |

---

## 2. Authentication

### The requester

An action's implementation finds the requester in `ApiContext.user()`: `ApiInvoker` resolves it for each call, from the session's access token, through the `ApiAuthenticator` you give the `ApiRegistry`. Its `roles()` are **the names of the user's roles**, for an action that is not for every signed-in user.

```java
public interface SecurityContext {
    Long userId();
    String userName();
    Set<String> roles();          // "ADMIN", "CUSTOMER", ...
}
```

### The authentication service

Implement `AuthenticationService` and register it in `AuthenticationService.BEAN` at startup. Its contract is a **SCRAM-SHA-256** sign-in (RFC 5802/7677): the password never travels, and what the server stores — a `ScramVerifier` — signs no one in:

| Method | Does |
|--------|------|
| `challenge(userName)` | A single-use nonce for that user, and the salt and iterations of its verifier (made-up but stable for an unknown user) |
| `login(userName, proof, nonce)` | Checks the client's proof against the verifier (`Scram.verifyProof`) and opens a session: access token, refresh token, the session's public key and the server's signature, which the client checks (`Scram.ClientResponse.serverIsAuthentic`). May throw `TooManyRequestsException` when the account must wait |
| `refresh(refreshToken)` | Renews the tokens |
| `logout(refreshToken, persistentToken)` | Ends the session of that device, and forgets its persistent token |
| `resolveToken(jwt)` | The `SecurityContext` of a bearer token, or `null` |
| `login(..., persistent)` / `loginWithPersistentToken(...)` | "Remember me": a sign-in asked to be persistent answers a random token, whose digest the server keeps; the token starts a new session while the user stays as it was |

The client's side is `Scram.respond(userName, password, challenge)`: the proof to send and the signature to expect. `PasswordVerifiers.fromPassword` makes the verifier to store, with a fresh salt and `ScramVerifier.DEFAULT_ITERATIONS` (4096); `PasswordVerifiers.fromDigest` converts a stored `PasswordUtil.hashPassword` digest into the verifier of the same password.

Sign sessions wherever the actions run: WDC Store requires `security.jwt.secret` in every host, and has no unsecured mode.

### Sign-in and sessions, ready-made

`framework-auth` implements the service, and `framework-api` (`api.session`) the actions that publish it: `SignInChallenge`, `SignIn`, `SessionResume`, `SessionRenew`, `SignOut` and `SessionQuery`, listed in `SessionApi.ALL`. `framework-cube-session` adds the cycle on the presentation side. The application gives four things.

**Its users.** `AuthUsers` finds a user by login, matched by `LoginKey`, or by id. It answers the id, login, name, verifier, roles and a stamp of what the sessions stand on:

```java
public final class PetShopAuthUsers implements AuthUsers {

    @Override
    public AuthUser byLogin(String login) {
        return login == null ? null : find(PS_STAFF.LOGIN_KEY.eq(LoginKey.of(login)));
    }

    @Override
    public AuthUser byId(long userId) {
        return find(PS_STAFF.ID.eq(userId));
    }

    private static AuthUser find(Condition which) {
        var row = PetShopDSLContext.current()
                .select(PS_STAFF.ID, PS_STAFF.LOGIN, PS_STAFF.NAME, PS_STAFF.VERIFIER, PS_STAFF.ROLES)
                .from(PS_STAFF)
                .where(which)
                .fetchOne();
        if (row == null) {
            return null;
        }
        var roles = List.of(row.value5()
                .split(","));
        return new AuthUser(row.value1(), row.value2(), row.value3(), row.value4(), roles,
                AuthUsers.stamp(row.value2(), row.value5(), row.value4()));
    }
}
```

**Its tables.** List the migration among the application's own, before any that uses the tables. A prefix names the tables; the users table and its id column are the target of the sessions' foreign keys:

```java
var tables = AuthTables.prefixed("PS_")
        .withUsers("PS_STAFF", "ID");
new MigrationRunner(connection).run(List.of(tables.migration(dsl), new Migration0001Baseline(dsl)));
```

This creates `PS_USER_SESSION`, `PS_AUTH_NONCE`, `PS_LOGIN_FAILURE` and `PS_PERSISTENT_LOGIN`, each only if missing.

**The service and the actions.** At startup, install the service and register its actions with the rest. The service evicts the expired sessions and challenges every hour on the server's scheduler, and closing it cancels that. The last argument of `register` is the limit of sign-in calls per client address and minute:

```java
var auth = new AuthenticationServiceImpl(
        new AuthSettings(new PetShopAuthUsers(), jwtSecret, PetShopDSLContext::current, scheduler)
                .withTables(tables)
                .withRefreshTokenTtl(Duration.ofDays(7))
                .withEvents(cluster)            // the notices between instances, when there are several
                .withMeters(meters));           // what the host counts, when it counts
AuthenticationService.BEAN.set(auth);
cleanUp.push(auth::close);

var registry = new ApiRegistry(PetShopTransactions.BEAN::get, authenticator);
SessionApiImpls.register(registry, config::authRequestsPerMinute);
PetShopApiImpls.register(registry);
registry.requireExactly(PetShopApi.ALL);       // the application's actions and SessionApi.ALL
```

**The presentation.** The application extends `SessionApplication`. It names the storage key of the persistent token and adds what is its own in the hooks. The session's answer carries only id, name and roles. What the application keeps about its user beyond that it reads with an action of its own:

```java
public abstract class PetShopApplication extends SessionApplication {

    protected PetShopApplication(ActionsOf actionsOf) {
        super(PLACES, "petshop.authToken", actionsOf);
    }

    @Override
    protected void sessionStarted(SessionUser user) {
        this.profile = this.actions()
                .run(new ProfileQuery())
                .profile();
    }

    @Override
    protected void sessionEnded(SessionEnd how) {
        this.profile = null;
        if (how == SessionEnd.LOST) {
            new LoginKeys(this)
                    .withSessionExpired(true)
                    .flip();
        }
    }
}
```

The login presenter signs in with `app.getSession().signIn(login, password)`, then calls `app.startSession(signedIn.user(), signedIn.persistentToken())` inside the `try` that undoes the sign-in when the session cannot start or the first screen cannot open. The root presenter calls `app.resumeSession()` on its first navigation. Signing out is `app.endSession()`. An action that needs the session, refused with `SESSION_EXPIRED`, loses it in the runner `app.actions()` hands out; in `alertUnexpectedError`, `endedTheSession(caught)` tells such a refusal, so the alert shows nothing else.

---

## 3. Authorizing your actions

Your presenters reach the server through **actions** (`framework-api`): a class per thing a screen asks, with its request values and a contract (`ActionContract`) that says how it goes over REST; the application's `ActionRunner` carries it out, in the server's process or over REST. Each action has one implementation on the server (an `ApiCall<Action, Body>`, made for each call), and **that implementation is where authorization lives**: it decides who may take the action, for its one use, and builds the query itself. The client sends no criteria and no projection, so it cannot ask for a field or a row the action does not reach.

### 3.1 Public or not

An action is refused without a session — `Api.Error.SESSION_EXPIRED`, 401, before its request is read — unless its contract marks it public. Keep public only what an anonymous client must reach: in WDC Store, the sign-in actions. A client sends no access token on a public action.

```java
public static final class Contract extends ActionContract<SignInChallenge, Challenge, Outcome> {

    private final ActionBody<UserName> user = body(UserName.CODEC, UserName.class, "Who signs in");

    private Contract() {
        super(HttpMethod.POST, "/auth/challenge", "session",
                "The challenge of a sign-in: a nonce, and the salt and iterations of the user's verifier",
                ActionAnswer.of(Challenge.CODEC, Challenge.class), Api.Error.TOO_MANY_REQUESTS);
        markPublic();
    }
    // write, read and outcome
}
```

### 3.2 Decide in the implementation

Its constructor gets the call's `ApiContext` — the user (`null` only for a public action), the client's address, its language, time zone and clock — and `run(action)` the action. Take the user from the context, never from the request:

```java
public final class PurchaseCreateImpl implements ApiCall<PurchaseCreate, Long> {

    /** The session's user, whatever the request says: the call is theirs. */
    private final long userId;

    public PurchaseCreateImpl(ApiContext context) {
        this.userId = context.requireUser().userId();         // no session: refused before the transaction opens
    }

    @Override
    public Long run(PurchaseCreate action) {
        // ... check the lines; a bad one is new ApiException(PurchaseStructs.Error.INVALID_ITEM)
        // ... insert the purchase for this.userId, with no date and no price from the client
    }
}
```

Look up what an id from the request names **and** its owner, so another user's row is simply not found:

```java
var found = this.purchases.fetch(new PurchaseCriteria()
        .withPurchaseId(action.purchaseId())
        .withUserId(this.userId)
        .withProjection(projection()), 0, 1);
if (found.isEmpty()) {
    throw new ApiException(PurchaseStructs.Error.NOT_FOUND);
}
```

An action for some roles declares them (`ProductPriceUpdate.ROLES`), and its implementation's constructor starts with `context.requireRole(ProductPriceUpdate.ROLES)`: 403 `api.FORBIDDEN` to a user holding none. Project only what the screen shows: what the implementation does not read cannot leak.

### 3.3 Answer by error codes

An expected failure is an item of an enum implementing `ApiError`, with its HTTP status (`PurchaseStructs.Error.NOT_FOUND`, 404). Throw `ApiException(item, params)`; declare the items an action may answer in its contract (the errors of its `ActionContract`), and the client throws them back as the same `ApiException`. `ApiInvoker` maps the domain's failures, each with the text of the error itself, never the exception's message: an `AccessDeniedException` to `Api.Error.FORBIDDEN` (403), a `NotFoundException` to `Api.Error.NOT_FOUND` (404), a `TooManyRequestsException` to `Api.Error.TOO_MANY_REQUESTS` (429, with its `seconds`), an `InvalidRequestException` to `Api.Error.INVALID_INPUT` (400, the one that keeps its detail: it says what to fix), the database out of reach (`DatabaseOutage`: an `OfflineException`, or a JDBC connection failure anywhere in the causes) to `Api.Error.UNAVAILABLE` (503), anything else to `Api.Error.INTERNAL` (500), with the detail only in the server's log. Then an item the action does not declare is the server's mistake, and goes out as `Api.Error.INTERNAL` too — `Api.Error.FORBIDDEN`, `NOT_FOUND` and `TOO_MANY_REQUESTS` included, which an action declares when it may answer them (`Api.Error.isDeclaredByTheAction()`); the other items of `Api.Error` any action may answer; a client that gets a code it does not know (a newer server) takes it as `Api.Error.INTERNAL`, and a gateway's answer without a failure body (502, 503, 504) as `Api.Error.UNAVAILABLE`, so the screen shows the text of a code, never what the server wrote for its log.

### 3.4 Writes and their transaction

A `POST`, `PUT`, `PATCH` or `DELETE` action runs inside one transaction of the module, opened by `ApiInvoker`; one that must keep its own transactions — a refused sign-in still records its failure — is registered with `registerOwnTransactions`. Make a write that takes several rows one action: no transaction crosses the network. What the server decides is not in the request: WDC Store records an item's price from its product, in the `INSERT`, and never takes one from a client.

### 3.5 Test both ways

Run the action in the process and over REST, with a real sign-in per test user — WDC Store's `TestEnvironment` runs in `LOCAL` and `REST` modes, and `RestSession.signIn("jdoe")` signs in — and assert both what a user reaches and what it is refused (another user's receipt is `NOT_FOUND`).

---

## 4. Criteria: alternative groups and searches

Every `Criteria` has **alternative groups**, `anyOf()`: the criteria matches when its own fields match **and** at least one group does — what server code uses to restrict rows by several scopes ("my rows, or my store's"). Translate them in each repository's `ApplyConditions`, with the same `apply`:

```java
return CriterionTranslator.and(Arrays.asList(
        CriterionTranslator.translate(enProduct.ID, criteria.productId()),
        CriterionTranslator.translate(enProduct.NAME, criteria.name()),
        CriterionTranslator.anyOf(criteria.anyOf(), this::apply)));
```

Criteria do not travel: an action's implementation makes them on the server from its request. A client free to send any tree of `OR`s over any columns eventually sends the query no index supports. When a client needs a **search** — a term in the name, the code or the document — add a criteria field for it, and let the repository choose the columns:

```java
// a "term" criteria field, searched in the name and the description
CriterionTranslator.translateAny(List.of(enProduct.NAME, enProduct.DESCRIPTION), criteria.term())
```

---

## 5. Hosts where the presenters run on the server

In the remote hosts (React, Flutter, TeaVM shell, Codename One) and in Vaadin, the presenters run on the server and call the same actions, in the process: the action's implementation decides on the data as it does over REST. The framework protects the channel; the presenter owns two duties.

**Automatic** (`framework-cube-remote`): session ids are signed and cannot be forged; the client's sensitive values (its storage, the access token) are encrypted with AES-GCM under a key agreed per connection in the handshake (ECDH P-256 + HKDF-SHA256, a new key on every reconnection); a navigation URL the server did not sign is replaced by the current state. The whole session id goes in the handshake, and the socket's path carries only its route; before the upgrade the host refuses (`403`) an `Origin` that is neither its own host nor an allowed one (`RemoteHostModule.withAllowedOrigins`), and with `requireTls` one that did not come over TLS; a client address has at most 50 live sessions and 60 inits a minute (`RemoteHosting.withAddressLimits`), and a socket 10 s to send its handshake.

**Yours:**

- **Hand every id that comes from an event to an action that scopes it.** An event's form data is chosen by the client, and the navigation the server builds from it is signed by the server itself — the signature does not vouch for the id. The action looks it up by id **and** owner ([3.2](#32-decide-in-the-implementation)), so another user's purchase is not found:

  ```java
  var receipt = app.actions()
          .run(new ReceiptQuery()
                  .withPurchaseId(purchaseId))
          .receipt();
  ```

- **Keep the scope to what the screen shows.** Everything in a scope reaches the client; mask on the server what the screen shows masked.

- **Deploy with production keys and TLS.** The protocol's own encryption covers only sensitive values, and its key agreement does not authenticate the server, so it guards only against a passive observer: serve everything over HTTPS/WSS, turn `requireTls` on (`RemoteHostModule.withTlsRequired`), and set your own secrets — the key that signs the session ids and addresses (which the WDC Store derives from its JWT secret), and the JWT secret.

---

## 6. Checklist

- [ ] An `AuthenticationService` is registered, and the `ApiRegistry` resolves access tokens through it; sessions are signed wherever the actions run.
- [ ] Only the actions an anonymous client must reach are public (`markPublic()`).
- [ ] Every implementation takes the user from `ApiContext`, never from the request, and scopes every id it receives to that user.
- [ ] No action answers a secret (passwords, tokens); fields the server decides are not in any request.
- [ ] Expected failures are `ApiError` items, declared in the action's contract.
- [ ] Each repository translates `anyOf`; criteria never travel, so a client's search over several columns is a field of the action's request.
- [ ] Action tests run in the process and over REST, signed in, per user.
- [ ] Presenters hand every id received in an event to an action that scopes it.
- [ ] The remote host allows only your sites' origins (`withAllowedOrigins`), requires TLS (`withTlsRequired`), and limits sessions per address (`withAddressLimits`) to what one client needs.
- [ ] Production: TLS everywhere, production keys, and the hardening items in [Security Architecture → Known Limitations](../../../docs/security-architecture.md#known-limitations-and-hardening).
