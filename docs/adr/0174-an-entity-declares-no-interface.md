# 0174. An entity declares no interface

- **Date:** 2027-01-02
- **Status:** Accepted; amends [0017](0017-fluent-entities-public-structs.md); follows [0109](0109-entities-and-criteria-have-no-codec.md)

## Context

Every entity implemented `KeyedEntity`, which exposed its `key()`. The key was for `EntityGraph`, which told an entity's codec that it had met the same instance again, so that it wrote a stub with the key instead of going round a cycle. ADR 0109 took the codecs out. Since then nothing used `EntityGraph`, and nothing read `key()` through the interface.

## Decision

**`KeyedEntity` and `EntityGraph` leave `framework-commons`.** An entity is a plain class with the fluent surface of ADR 0017. Its key is a field like the others, `id()`.

## Consequences

- An application's entities drop `implements KeyedEntity`, the import and the `@Override` of `key()`. An entity whose key has more than one field may keep a `key()` of its own, as a plain method.
- An entity still has no `equals`: a relation is compared by what the update writes of it, its keys or its values ([0151](0151-a-related-key-and-a-code-in-one-line.md), [0175](0175-a-list-of-related-entities-is-compared-by-its-keys.md)).

## Alternatives considered

- **Making `KeyedEntity` a base class, with `equals` by the key.** A list of items edited in place (the same keys, a new amount) would count as no change, and an update that compares it whole would leave the edit out, with no error.
