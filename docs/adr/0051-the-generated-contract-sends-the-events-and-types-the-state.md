# 0051. The generated view contract sends each event and types each scope's state

- **Date:** 2026-12-19
- **Status:** Accepted; amends [0043](0043-the-scope-declares-its-remote-contract.md) (what `GenerateViewContract` writes)

## Context

The generated contract gave the clients constants: the class id, each event's code, each form data name. Each view still wrote the send by hand: set each form field, cipher the one the scope ciphers, submit the code, in that order and with those names, about 130 times across React, Flutter, the TeaVM and SWT remote shells, Codename One and the probe. And each client read the scope it draws by key, with casts and defaults of its own, and declared the scope's shape and the structures it carries (a product, a receipt) by hand: a field renamed on the server broke nothing until a view showed an empty label.

## Decision

**One sender per event.** For each event a scope declares, the contract has a function named after its field and typed by it (`EventOf<Integer>` → a whole number): `ProductScope.onAddToCart(vsid, quantity)` in TypeScript, `ProductScope.onAddToCart(view, quantity)` in Dart, `StoreViewContract.ProductScope.onAddToCart(sink, quantity)` in Java. It sets the form data under the declared names, ciphers the values the scope declares with `FormParam.ciphered` (the password: `LoginScope.onEnter(vsid, userName, password)`), and submits the code. A view calls it; it never names a code or a form data name.

**The state, typed.** For each scope, the contract has its fields as the wire carries them (`ScopeSerializer`): their names (a scope held as `"<field>ViewId"`, a list of rows as `"<field>ViewIds"`), their types and their javadoc, as a TypeScript type (`ProductScopeState`), a Dart class over the scope's map and a Java class over it (`StoreViewContract.ProductScope.State`). The structures the fields carry (records and classes with public fields: `ProductInfo`, `Message`, `ScopeError`) get a type of their own, the same way. A field the wire always carries (a primitive) reads as a value; another may be absent.

**The Java clients send through one sink.** Their bridges differ, so the Java senders take a `StoreViewContract.EventSink` (`send(code, form)`, `secret(clearText)`), which each client implements once over its own bridge.

The constants stay, for what is not a send (a class id to register a view, a code a test asserts). In Dart an event's code is `onXxxCode`, since `onXxx` is its sender.

## Consequences

- A view sends an event in one typed call; a value of the wrong type, a value missing or one too many is a compile error, in every client.
- A field renamed or retyped on the server breaks the clients' builds, or the staleness test, instead of a label.
- What a field means is written once, on the scope, and the clients read it where they use it.
- The generator reads the scopes' javadoc from the sources; a generated file changes when a doc does, and `ViewContractTest` asks for it to be generated again.

## Alternatives considered

- **Senders only, the views keep reading the scope by key**: smaller, but the shape of the scope would stay written by hand in six clients.
