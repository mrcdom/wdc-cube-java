# 0109. Entities and criteria have no codec

- **Date:** 2026-12-26
- **Status:** Accepted

## Context

Each entity package held four classes: the entity, its criteria, its repository and a codec (`XxxCodec implements ModelCodec`), about 150 lines written by hand that wrote and read the entity, its projection and its criteria as JSON, with `CriterionCodec` for each criterion. They date from when the presentation reached the repositories over the wire. Since ADR 0041 it reaches the server only through actions, whose requests and answers are records with their own `JsonCodec`, and ADR 0046 keeps server code off the client. No production code used the codecs; only a test did.

## Decision

**Entities and criteria stay on the server, and have no codec.**

1. An entity package holds `Xxx`, `XxxCriteria` and `XxxRepository`.
2. `ModelCodec` and `CriterionCodec` leave `framework-domain`. `ProjectionCollectionCodec` keeps the reader of a slice number it used from `CriterionCodec` (`readSliceNumber`).
3. The Store's four codecs leave, with the test that used them.
4. An action's implementation makes the criteria on the server from its request. The alternative groups (`anyOf`) are server code, as before; a client's search over several columns is a criteria field of its own.

## Consequences

- A new entity is three classes; an application with many entities writes no JSON for them.
- What crosses the network is only an action's request and answer.
