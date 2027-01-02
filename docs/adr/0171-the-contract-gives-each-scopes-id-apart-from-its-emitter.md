# 0171. The TypeScript contract gives each scope's id apart from its emitter

- **Date:** 2027-01-02
- **Status:** Accepted; amends [0051](0051-the-generated-contract-sends-the-events-and-types-the-state.md)

## Context

A page registers every view at its start, each under its scope's `CLASS_ID`. In the TypeScript contract the id was only a static field of the emitter, so naming a scope brought its whole emitter, with every event it sends: a bundler does not take a static field without its class.

For a page whose views come with it that costs nothing, since each view brings its emitter anyway. An application that loads its modules' views on demand still carried every emitter in its first script. The pet shop measured 36.5 kB for 76 scopes, about 0.5 kB each, growing with every screen.

## Decision

**Beside each unit's file, the TypeScript contract has one with the ids alone.** `CartScope.ts` has `CartScope.id.ts` beside it, with one constant per scope of the unit, those nested included: `CartId`, `CartItemId`. It imports nothing.

A page registers a view that comes on demand under it: `bridge.register(CartId, View)`. The bridges already took an id.

`CartEmitter.CLASS_ID` stays, with the id written in it. A view that comes with the page is still registered under its emitter, which in React also checks a view class against its scope.

## Consequences

- A page's first script grows by an id per screen, not by an emitter. The emitter comes with the view that sends its events.
- The id is declared once, in the Java scope: both files are generated from it, and the guard test fails while one is stale.
- Two scopes of one simple name in different packages keep their ids apart, each at its package's path.
- In React, a view class (`BaseViewClass`) is bound by its registration, under its emitter. One that comes on demand is exported as a function component.
- The Dart and the Java contracts have no such file: no client of theirs loads a view on demand.

## Alternatives considered

- **One file with every id.** It would have to tell scopes of one name apart, and every new screen would change it.
- **One object that holds the ids.** Whether a page carries only the ids it names would depend on its bundler and on minification.
- **The emitter reading the constant.** One more import in each unit, for a value that is generated in both places.
