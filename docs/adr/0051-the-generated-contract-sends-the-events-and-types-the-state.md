# 0051. The generated view contract sends each event and types each scope's state

- **Date:** 2026-12-19
- **Status:** Accepted; amends [0043](0043-the-scope-declares-its-remote-contract.md) (what `GenerateViewContract` writes); amended by [0171](0171-the-contract-gives-each-scopes-id-apart-from-its-emitter.md)

## Context

The generated contract gave the clients constants: the class id, each event's code, each form data name. Each view still wrote the send by hand: set each form field, cipher the one the scope ciphers, submit the code, in that order and with those names, about 130 times across React, Flutter, the TeaVM and SWT remote shells, Codename One and the probe. And each client read the scope it draws by key, with casts and defaults of its own, and declared the scope's shape and the structures it carries (a product, a receipt) by hand: a field renamed on the server broke nothing until a view showed an empty label.

## Decision

**One sender per event, in an emitter bound to the view.** For each scope, the contract has an emitter, which a view makes once, bound to itself, and keeps in a field: `readonly send = new ProductEmitter(this)` in TypeScript, `late final send = ProductEmitter(this)` in Dart, `new ProductScopeContract.ProductEmitter(sink)` in Java. For each event the scope declares, the emitter has a sender named after its field and typed by it (`EventOf<Integer>` → a whole number): `this.send.onAddToCart(quantity)`. It sets the form data of the view's scope under the declared names, ciphers the values the scope declares with `FormParam.ciphered` (the password: `send.onEnter(userName, password)`), and submits the code. A view calls it; it never names a code, a form data name or, at each send, the scope it sends to. The TypeScript emitter reads the view's `vsid` at each send, since a React view gets it only once made.

**The state, typed.** For each scope, the contract has its fields as the wire carries them (`ScopeSerializer`): their names (a scope held as `"<field>ViewId"`, a list of rows as `"<field>ViewIds"`), their types and their javadoc, as a TypeScript type (`ProductState`), a Dart class over the scope's map and a Java class over it (`ProductScopeContract.ProductState`). The structures the fields carry (records and classes with public fields: `ProductInfo`, `Message`, `ScopeError`) get a type of their own, the same way. A field the wire always carries (a primitive) reads as a value; another may be absent.

**State and emitter.** A view sees each scope as two things: its state, which it draws, and its emitter, which sends its events. They are named after the scope without the suffix `Scope`: `ProductScope` gives `ProductState` and `ProductEmitter`, the nested `CartItemScope` gives `CartItemState` and `CartItemEmitter`, the same names in every client. The emitter carries the scope's `CLASS_ID` too, as a static member, since it is what takes a send to the right view: the view registers under `ProductEmitter.CLASS_ID`.

**One file per unit.** Each top-level scope class is a file, with the scopes nested in it (`CartScope` holds `CartItemScope`), and each structure is a file, at the path of its Java package taken from the application's package (`presenter/restricted/cart/CartScope.ts`, `.../cart/cart_scope.dart`, `<client>.contract.presenter.restricted.cart.CartScopeContract`; a class outside the application's package, at its whole package). A view imports only what it draws; two screens may have scopes of one simple name; a change to a screen rewrites its files and no other. The generator writes only the files that changed and deletes, under each client's contract folder, the files no scope makes any more; `ViewContractTest` fails while one is stale, missing or left over. The Java classes carry the suffix `Contract`, since the Java clients also use the presentation's own classes of those names.

**The Java clients send through one sink.** Their bridges differ, so a Java emitter is made over a `ViewContract.EventSink` (`send(code, form)`, `secret(clearText)`), which each client implements once over its own bridge.

**No other constants.** Besides the senders, the emitter holds only the scope's `CLASS_ID`. An event's code and its form data names are written inside its sender, which nobody edits: a constant for them would invite a view to build the send by hand again. A code or a name changed on the server changes the sender, and the staleness test asks for it to be generated again.

## Consequences

- A view sends an event in one typed call; a value of the wrong type, a value missing or one too many is a compile error, in every client.
- A field renamed or retyped on the server breaks the clients' builds, or the staleness test, instead of a label.
- What a field means is written once, on the scope, and the clients read it where they use it.
- The generator reads the scopes' javadoc from the sources; a generated file changes when a doc does, and `ViewContractTest` asks for it to be generated again.

## Alternatives considered

- **One file per client**: simple, but an application of thousands of screens would make each file huge, rewrite it on every change and give every view every scope.
- **One file per package**: fewer files, but a package with many scopes is a big file again.
- **Static senders that take the view's id at each call** (`ProductEvents.onAddToCart(vsid, quantity)`): no object per view, but every call names the scope it sends to, which the view already knows.
- **Senders only, the views keep reading the scope by key**: smaller, but the shape of the scope would stay written by hand in six clients.
