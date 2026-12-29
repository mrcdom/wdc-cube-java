# 0135. A projection reads its values by a short name

- **Date:** 2026-12-29
- **Status:** Accepted

## Context

A projection is an entity whose non-null fields name what a query reads, written with the sentinel values of `ProjectionValues` (`framework.domain.projection`): `new Pet().withId(i64).withName(str)`. The values are instance fields of its one instance, `ProjectionValues.INSTANCE`, so a static import cannot reach them, and every method that projects began with the same line, `var pv = ProjectionValues.INSTANCE;`. An application with many projections repeats that line in each of them, and a static import of `INSTANCE` reads as `INSTANCE.i64`, which says nothing.

## Decision

`ProjectionValues` names its instance a second time, `public static final ProjectionValues PV = INSTANCE`, for a static import:

```java
import static br.com.wdc.framework.domain.projection.ProjectionValues.PV;

return new Pet()
        .withId(PV.i64)
        .withName(PV.str)
        .withOwner(new Customer()
                .withId(PV.i64));
```

A projection is written so, with no declaration of its own: the repositories' `newProjection`, the actions' implementations and the tests. `INSTANCE` stays, for what holds the instance itself.

## Consequences

- No method declares the values before it projects; the Store's 22 files that did read `PV` directly.
- Code that names `INSTANCE` keeps working; `PV` is the same object.

## Alternatives considered

- **Static fields for the values** (`ProjectionValues.i64`): a static import of each value would read `withId(i64)`, but it takes one import per value used, and the instance's methods (`singletonList`, `singletonSet`) would change for every caller.
- **A constant of its own in each class** (`private static final ProjectionValues PV = ProjectionValues.INSTANCE`): the same reading, and one declaration per class instead of per method.
