# 0128. The actions a presentation runs in its process run at its clock

- **Date:** 2026-12-29
- **Status:** Accepted; amends [0101](0101-the-client-tells-its-language-and-time-zone-and-the-application-has-a-clock.md) and [0107](0107-presenters-are-tested-on-a-test-host.md)

## Context

The application has a clock ([0101](0101-the-client-tells-its-language-and-time-zone-and-the-application-has-a-clock.md)): `app.clock()`, in the client's time zone, which a test fixes with `setClock`. The test host fixes it at `TestHost.NOW` ([0107](0107-presenters-are-tested-on-a-test-host.md)). An action's implementation has a clock of its own, `ApiContext.clock()`, which the invoker took from the server's `ApiLocales` and nothing else.

So a presentation that ran its actions in its own process saw two "now"s. Under test, the presenter's today was 2026-01-15 and its actions' was the real day. A cash register screen asked for the register of the 15th and found none: the action had opened today's.

## Decision

An action a presentation runs in its process runs at the presentation's clock.

- `SessionApplication.ActionsOf` gets the application's clock with the other values it hands the runner: `of(session, clientAddress, locale, clock)`, where `clock` asks `app.clock()` at each call, so a clock fixed after the runner was made counts.
- `LocalActionRunner` takes it (`Supplier<Clock>`, `null` for none) and hands it to the invoker. The invoker runs the call at that moment, in the call's time zone: `ApiContext.clock()`, `today()`. Without one, the server's clock (`ApiLocales.clockOf`), as before.
- A runner over REST leaves the clock to the server: the client's clock never travels.
- `TestHost` says so: the presentation and its in-process actions share one "now", `TestHost.NOW` unless the test sets another (`app.setClock(null)` gives back the system's).

```java
// the Store's factory, the method reference every host passes
public static ActionRunner actions(ApiSession session, Supplier<String> clientAddress,
        Supplier<ClientLocale> locale, Supplier<Clock> clock) { ... }

super(StoreApiImpls::actions);   // the application passes this::clock itself
```

## Consequences

- Under test, an action's "today" is the presenter's. A test whose data are anchored on the real day sets `app.setClock(null)`.
- In production, the application's clock is the system's in the client's time zone, the same moment as the server's: nothing changes.
- Every `ActionsOf` takes a fourth argument; a lambda that ignores it names it.
