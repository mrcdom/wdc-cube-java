# 0136. Every field of a criteria is set by its `withXxx`

- **Date:** 2026-12-29
- **Status:** Accepted; amends [0012](0012-criteria-are-fields-of-criterion.md)

## Context

A criteria declared fluently mixed two shapes. A value went by the field's shortcut, `withUnitId(unitId)`; any other condition went through the field's getter, which answers the criterion, and the operator answered the criteria:

```java
new VisitCriteria().unitId()
        .in(units)
        .start()
        .ge(day.atStartOfDay())
        .start()
        .lt(day.plusDays(1).atStartOfDay())
```

Every call had the same indentation, though the chain went down to a criterion and back up, so where one condition ended was not on the page; and some fields were set by a `withXxx` and others not.

## Decision

- **Each field of a criteria has a `withXxx(condition)`** beside its value's shortcut, `withXxx(value)`. It takes a `Consumer` of the field's criterion, runs it, and answers the criteria. Its body is one line, `Criteria.with(this, field, condition)` (a static method of the `Criteria` interface, so no base class is needed):

  ```java
  /** A condition on {@code start}; two conditions are two calls. */
  public VisitCriteria withStart(Consumer<ComparableCriterion<VisitCriteria, LocalDateTime>> condition) {
      return Criteria.with(this, start, condition);
  }
  ```

- **A fluent declaration sets every field by its `withXxx`**, one call a line, one condition a call. Two conditions on one field are two calls, and they accumulate with `AND` as before. A test with no value reads as a method reference:

  ```java
  new VisitCriteria()
          .withUnitId(unitId -> unitId.in(units))
          .withStart(start -> start.ge(day.atStartOfDay()))
          .withStart(start -> start.lt(day.plusDays(1).atStartOfDay()))
          .withParentId(Criterion::isNull)
          .withProjection(projection)
  ```

- **The getters stay**: the repositories' `ApplyConditions` and the delete guards read the fields through them, and an operation on a criteria already made, `criteria.name().clear()`, goes through the getter.
- **`or()` and `and()` answer the criterion's own class**, so a condition goes on with its operators: `withName(name -> name.or().matchingWords(text))`. `ComparableCriterion` and `TextCriterion` override both with their own return type; **an application's subclass of `Criterion` does the same**, two overrides of three lines each.

## Consequences

- A declaration reads as a list of fields, each condition on its own line, and every field is set the same way.
- A criteria class grows by one method per field, of three lines.
- `withXxx(null)` would be ambiguous between the two overloads; a `null` value is passed typed, as it comes from a variable, which is how a screen's filter reaches it.

## Alternatives considered

- **A self type on `Criterion`** (`Criterion<C, T, S extends Criterion<C, T, S>>`, `or()` answering `S`), so a subclass needs no override: every declaration and use of `Criterion<C, T>`, `ComparableCriterion<C, T>` and `TextCriterion<C>` would change, in the framework and in every application, for a case two overrides cover.
- **A base class for criteria** holding a protected `with(criterion, condition)`: the criteria implement an interface, and a static method on it gives the same one line without a superclass.
