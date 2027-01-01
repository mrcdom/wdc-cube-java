# 0137. An implementation is made for each call

- **Date:** 2026-12-29
- **Status:** Accepted; amended by [0139](0139-every-implementation-is-made-for-each-call.md) (one model: the registration by an instance is gone); amends [0060](0060-an-action-declares-its-contract-and-the-application-runs-it.md) and [0120](0120-an-implementations-shared-code-has-one-role-per-class-grouped-by-a-prefix.md)

## Context

An action's implementation, `ApiImpl`, kept no state: one instance served every call, and `run(action, context)` received the call. So everything that belongs to the call (the context, what the implementation made of it, the repositories bound to the request) went from method to method as a parameter. In an application with many implementations, most of them began their `run` by making their repositories from the context, their helper methods took them only to hand them on, and a long `run` stayed long, since each step split from it cost a parameter more. The `Aux` classes that help an implementation ([0120](0120-an-implementations-shared-code-has-one-role-per-class-grouped-by-a-prefix.md)) could already be made per call; the implementation could not.

## Decision

- **An implementation may be made for each call**: an `ApiCall<A, B>` (`framework.api.server`), whose `run(action)` answers the body alone, registered by a factory that makes it from the call's context, `registry.register(Xxx.CONTRACT, XxxImpl::new)`. The invoker makes one per call and runs it.
- **The call's state goes in its final fields**, made in its constructor (the context, the repositories, the user, what it makes of them), and its steps are instance methods that read them, with no parameter to hand them on.
- **The constructor reads nothing.** It runs before the call's transaction opens, since what it makes decides whether one opens: it only keeps what it makes of the context, and the reads are `run`'s.
- **`ApiImpl.OwnTransactions` is read from what the factory made**, as it is read from an instance: one mark, the same on both kinds, and whoever runs the action decides before running it.
- **The registration by an instance stays**: an `ApiImpl`, `run(action, context)`, one instance for every call, for an implementation that has nothing per call (the framework's session actions).
- **The Store's implementations are all made per call**, as the reference: each takes the context in its constructor and keeps the repositories it reaches.

## Consequences

- A long implementation splits into named steps over its fields, and the helpers lose the parameters they only handed on.
- One object more per call, which a call's work dwarfs.
- A reading in the constructor would run outside a write's transaction; the rule says it does not, and the reviews and the ADR are what keep it.

## Alternatives considered

- **The mark declared at the registration** (`register(contract, XxxImpl::new, OWN_TRANSACTIONS)`), so the constructor could run inside the transaction: the mark would live in two places, and a class made by a factory could still implement `OwnTransactions` with no effect, which the registry cannot check.
- **Only the registration by an instance, with a per-call object made inside `run`**: every implementation would repeat the same two lines to make it, which is what the factory does once.
