# 0110. The background work gets its scheduler

- **Date:** 2026-12-27
- **Status:** Accepted; amended by [0140](0140-the-background-work-runs-on-a-few-threads-and-a-cancel-does-not-interrupt.md) (four threads; a cancel does not interrupt; nothing runs after `close()`)

## Context

Three parts of the framework run work in the background: the remote sessions' registry (the flush of the views changed off a message, every 50 ms, and the release of the expired sessions), `RemoteHosting.forEachApplication` (a notice to every live view, each off the caller's thread) and `AuthenticationServiceImpl` (the hourly eviction of expired sessions, challenges and forgotten sign-in failures). Each looked up the global `ScheduledExecutor.BEAN`, and the framework shipped no implementation of it. When it was empty, each went on half-working: the registry logged a WARN and served pages without its flush, so a screen drew only what its last answer carried and never what changed after it; the authentication service skipped its eviction without a word; the notices ran on the caller's thread. When it was set, the eviction was never cancelled. The framework's own convention is that an infrastructure component receives its dependencies in its constructor; these looked them up.

## Decision

**The background work receives its scheduler, and the framework provides one.**

1. `ThreadScheduledExecutor` (`framework-commons`) is a `ScheduledExecutor` over a `ScheduledExecutorService`; `ofVirtualThreads(name)` runs each task on a virtual thread named `<name>-<n>`. Removing a registration cancels its task; `close()` stops the service.
2. The registry starts with `init(scheduler, cleanUp)`, and the host's module with `start(scheduler, cleanUp)`; `cleanUp` stops the flush and the expiry. `RemoteHosting.forEachApplication` runs on the registry's scheduler, and refuses a registry not started.
3. `AuthSettings` takes the scheduler with what it requires (the users, the secret, the `DSLContext`). `AuthenticationServiceImpl` keeps its eviction's registration, and `close()` cancels it; the server pushes it on its clean-up.
4. Without a scheduler, these refuse to start (`NullPointerException` naming it), instead of serving incomplete pages.
5. `ScheduledExecutor.BEAN` stays: it is the application's, for its presenters' timers, and a local host sets its own (the Vaadin, SWT and browser ones run a task where its view lives). A server makes one scheduler and both hands it to the framework and publishes it there.

## Consequences

- A server sets up its background work in three lines, and forgetting it fails at start:

  ```java
  var scheduler = ThreadScheduledExecutor.ofVirtualThreads("background");
  cleanUp.push(scheduler::close);
  // new AuthSettings(users, jwtSecret, dsl, scheduler) ... cleanUp.push(auth::close);
  // module.start(scheduler, cleanUp);
  ```

- An application writes no adapter; the Store's left, with its backend's thread factory.
- Starting and stopping servers in one JVM leaves nothing scheduled behind: the eviction is cancelled with the rest.
- The host conformance runner starts its registry on a scheduler that runs nothing, which it said before only by having none: the fixtures stay deterministic, and a step that expects a pushed message flushes itself.

## Alternatives considered

- **Keep looking up `ScheduledExecutor.BEAN`, and fail when it is empty.** Fewer signatures change, but the dependency stays hidden in a global, and a missing scheduler shows only when the code first runs.
- **Make a scheduler when none is set.** No setup at all, but two schedulers could exist without anyone knowing, and who owns which threads is unclear.
