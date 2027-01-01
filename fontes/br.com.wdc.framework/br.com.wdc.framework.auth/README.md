# auth

Sign-in and sessions on the server: SCRAM-SHA-256 sign-in, JWT access tokens bound to a session kept in the database, refresh tokens, persistent sign-ins, the wait after failed sign-ins, the implementations of the session actions and the migration of their tables ([ADR 0105](../../../docs/adr/0105-sign-in-and-sessions-are-modules-of-the-framework.md)). Server only: the client side may not take it.

```xml
<dependency>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-auth</artifactId>
</dependency>
```

The application implements one interface, `AuthUsers`. The contract of the actions (`SignIn`, `SessionResume`, ..., `SessionApi.ALL`) and the client session (`UserSession`) are in `framework-api`, package `api.session`; the cycle on the presentation side is [`framework-cube-session`](../br.com.wdc.framework.cube.session/README.md).

## What the application writes

Its users, as the sign-in needs them, read outside the repositories' data policies:

```java
public final class StoreAuthUsers implements AuthUsers {

    @Override
    public AuthUser byLogin(String login) {
        return login == null ? null : find(EN_USER.USERNAME_KEY.eq(LoginKey.of(login)));
    }

    @Override
    public AuthUser byId(long userId) {
        return find(EN_USER.ID.eq(userId));
    }

    // find(...): id, login, name, SCRAM verifier, roles, and AuthUsers.stamp(login, roles, verifier)
}
```

## Wiring it

```java
// 1. the tables, first in the application's migrations
List.of(AuthTables.DEFAULT.migration(dsl), new Migration0001Baseline(dsl, connection) /* ... */);

// 2. the service, on the server's scheduler
var service = new AuthenticationServiceImpl(new AuthSettings(new StoreAuthUsers(), jwtSecret,
        StoreDSLContext::current, scheduler)
        .withRefreshTokenTtl(Duration.ofDays(7))
        .withEvents(events));
AuthenticationService.BEAN.set(service);
cleanUp.push(() -> {
    service.close();
    AuthenticationService.BEAN.set(null);
});

// 3. the six actions, with the application's own
SessionApiImpls.register(registry, StoreConfig::getAuthRequestsPerMinute);
registry.requireExactly(StoreApi.ALL);       // includes SessionApi.ALL
```

## Classes

| Class | Responsibility |
|-------|----------------|
| `AuthUsers` | The application's users: `byLogin(login)` (matched by `LoginKey`) and `byId(id)`; `stamp(parts...)` digests what the sessions stand on |
| `AuthUser` | A user as the sign-in sees it: id, login, name, verifier, roles, stamp |
| `AuthSettings` | What the service is made of: the users, the JWT secret (refused unless it follows `JwtSecretRule`), the module's `DSLContext` supplier and the scheduler; optional `withTables`, `withRefreshTokenTtl` (7 days), `withEvents`, `withMeters`, `withThrottle` |
| `JwtSecretRule` | What a JWT secret must be: at least 32 bytes, not the framework's example, and none of the examples the application adds (`require(secret, alsoPublic...)`); `AuthSettings` applies it |
| `JwtSecretFile` | The configured `security.jwt.secret`, or, when there is none, the work directory's own, generated on the first start and kept in `config/jwt.secret` |
| `AuthenticationServiceImpl` | The `AuthenticationService`: challenge, sign-in, renewal, sign-out, persistent sign-in, `resolveToken`, `endSessionsOf(userId)`; `signIn`, `renew` and `resume` answer with the user read last (`Started`), which the session actions greet with no read of their own; evicts expired rows every hour; `close()` cancels that |
| `AuthTables` | The four tables (`<prefix>USER_SESSION`, `AUTH_NONCE`, `LOGIN_FAILURE`, `PERSISTENT_LOGIN`) and their `migration(dsl)`; `DEFAULT` is prefix `EN_` over `EN_USER.ID`, `prefixed(...)` and `withUsers(...)` name others; a prefix is never empty, and one other than `EN_` is a migration of its own (`AuthTables_<prefix>`) |
| `SessionEvents` | How the instances tell each other a session changed; `NONE` for one instance |
| `AuthMeters` | What the host counts, for its metrics; `NONE` counts nothing |
| `LoginThrottle` | The wait per account after failed sign-ins, kept in the database |
| `PersistentLogins` | The persistent sign-ins, each kept only as the SHA-256 of its token |
| `AccessContextCache` | The sessions this instance has read, in memory; the database is read on a miss |
| `api.SessionApiImpls` | `register(registry, signInsPerMinute)`: the implementations of the six session actions |
| `api.AddressRateLimit` | The limit of sign-in calls per client address and minute, per instance |

## Rules

- `AuthenticationService.BEAN` holds the service; the session actions and the registry's authenticator read it there.
- The JWT secret is at least 32 bytes and none of the public examples (`JwtSecretRule`, applied by `AuthSettings`; an application refuses its own examples too with `JwtSecretRule.require(secret, alsoPublic...)`), and the same on every instance that serves the same clients.
- A change of a user's login, password or roles, or the user's deletion, ends their sessions (`endSessionsOf`) once it commits.
- With several instances, `withEvents` gets the mesh's `SessionEvents`.

## See also

- [Securing an application](../docs/security-guide.md#sign-in-and-sessions-ready-made): the full walk-through
- [Putting an application together](../docs/hosting-guide.md#5-sign-in-and-sessions): where it goes in the start
- [Security architecture](../../../docs/security-architecture.md): the threat model
- [ADR 0024](../../../docs/adr/0024-scram-sign-in.md) (SCRAM), [ADR 0029](../../../docs/adr/0029-sessions-in-the-database-and-a-mesh-between-instances.md) (sessions in the database), [ADR 0054](../../../docs/adr/0054-the-persistent-sign-in-is-a-server-side-record.md) (persistent sign-in), [ADR 0110](../../../docs/adr/0110-the-background-work-gets-its-scheduler.md) (the scheduler)
