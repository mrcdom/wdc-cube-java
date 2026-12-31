# 0139. Every implementation is made for each call

- **Date:** 2026-12-30
- **Status:** Accepted (its point on `ApiCall.OwnTransactions` is superseded by [0152](0152-a-write-that-keeps-its-own-transactions-is-said-at-its-registration.md): the registration says it); amends [0137](0137-an-implementation-is-made-for-each-call.md) and [0060](0060-an-action-declares-its-contract-and-the-application-runs-it.md); amended by [0163](0163-who-may-is-decided-before-the-transaction.md)

## Context

[0137](0137-an-implementation-is-made-for-each-call.md) made an implementation that is made for each call, an `ApiCall`, and kept beside it the one instance that serves every call, an `ApiImpl` with `run(action, context)`, for an implementation that has nothing per call. Two models meant two ways to write, read and teach the same thing, with the same mark (`OwnTransactions`) on both and a registry that adapted one to the other. What an instance spared, one object per call, is nothing beside a call's work. The framework had, besides, two types named `ApiCall`: the implementation on the server and the call as it goes over the wire (`framework.api`), so a reader had to look at the package to know which one a text meant.

## Decision

- **Every implementation is an `ApiCall<A, B>`**, made for each call from its context by the factory it is registered with: `registry.register(Xxx.CONTRACT, XxxImpl::new)`. `ApiImpl` is gone, and so is the registration by an instance.
- **What every call shares goes in the factory**, which hands it to each one: the framework's sign-in actions share one limit per client address and are registered as `context -> new SignInImpl(addressLimit, context)`. An implementation that needs nothing of the context is made by `context -> new SignOutImpl()`.
- **`ApiCall.OwnTransactions` marks a write that keeps its own transactions**, read from what the factory made, as [0137](0137-an-implementation-is-made-for-each-call.md) decided. The constructor still reads nothing.
- **The call over the wire is an `ActionCall`** (`framework.api`): the method, the URI, the body and what goes with them, which a transport sends. `ApiCall` names only the implementation.

## Consequences

- One way to write an implementation, in the framework and in an application; the registry has one `register`.
- An application that registered an instance writes a factory: `new XxxImpl()` becomes `XxxImpl::new`, with the context in the constructor, and `run(action, context)` becomes `run(action)` over the field.
- A test that registers an implementation inline writes it curried, `context -> action -> ...`.
- A transport written against the wire's `ApiCall` names it `ActionCall`.

## Alternatives considered

- **Keep both models** ([0137](0137-an-implementation-is-made-for-each-call.md)): an object spared per call, for a second way to do the same thing.
- **The mark declared at the registration**: refused in [0137](0137-an-implementation-is-made-for-each-call.md), for the same reasons, which do not change with one model.
