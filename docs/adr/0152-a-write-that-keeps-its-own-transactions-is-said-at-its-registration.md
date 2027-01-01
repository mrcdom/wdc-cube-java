# 0152. A write that keeps its own transactions is said at its registration

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0139](0139-every-implementation-is-made-for-each-call.md) and [0069](0069-what-the-platform-shapes-and-what-is-kept-on-purpose.md)

## Context

- **The mark was read from the object made.** `ApiCall.OwnTransactions` was an interface on the implementation's class, and the invoker could only read it once the factory had made the implementation. Whether a write runs in a transaction is a fact of the action, known before anything is made.
- **Implementations could be lambdas.** `ApiCall` was a `@FunctionalInterface`, and the framework's own tests registered about twenty implementations as `context -> action -> { ... }`, with four actions declared inside one test file of a thousand lines. An implementation written that way has no name to find it by, and its state lives in the test's fields.
- **The reduced images were kept by the route.** The repository already filled and read the cache of the originals, outside a transaction; the image route kept a second cache of its own for the sizes it scaled to, and dropped it by the digest of the original.

## Decision

- **The registry says which writes keep their own transactions**: `registerOwnTransactions(contract, factory)` beside `register(contract, factory)`. `ApiCall.OwnTransactions` is gone. The registry lists, in one place, every action that runs outside the module's transaction: the framework's sign-in actions (`SessionApiImpls`).
- **The implementation is made before the transaction**, as before: a constructor reads nothing, and one that refuses the call refuses it with no transaction open.
- **Every implementation is a class.** `ApiCall` is no longer marked `@FunctionalInterface`, and its javadoc says each action has a class of its own. Java takes a lambda for any interface with one method, annotated or not; the rule is kept by the code and the tests, which register a class for each action: the framework's sample actions and their implementations are one per file (`api.server`'s `sample` package), sharing an `ItemShelf` and an `ItemImports` for what a test reads of them.
- **The repository keeps the reduced images too.** `ProductRepository.fetchImage(productId, size)` answers the image scaled to `size` pixels on its longer side, kept in `ProductImageCache` beside the original, and a change of the product drops both. The route asks the repository for the size and keeps nothing.

## Consequences

- An application that marked an implementation with `ApiCall.OwnTransactions` registers it with `registerOwnTransactions` instead and drops the interface from the class.
- The image route is HTTP only: the address, the `ETag` and the `304`. Every host that shows a product's image small asks the repository for the size.
- A Java implementation written as a lambda still compiles. Making that impossible would need `ApiCall` to be an abstract class, and every implementation would have to change from `implements` to `extends` for no other gain.
