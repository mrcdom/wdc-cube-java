# 0131. A day, a moment and a time are ISO text, typed in every client

- **Date:** 2026-12-29
- **Status:** Accepted; amended by [0141](0141-a-form-value-that-is-no-day-is-the-clients-mistake.md) (a form value that is no day is the client's mistake) and [0158](0158-the-store-decides-in-the-constructor-and-shows-the-clients-day.md) (the Store's purchase day is made in the presenter, in the client's zone); amends [0123](0123-a-scopes-enum-keeps-its-constants-in-the-view-contract.md) and [0127](0127-a-fields-writer-keeps-the-views-state-of-the-field.md)

## Context

A scope's `LocalDate`, `LocalDateTime` or `LocalTime` went out by its `toString()`, which leaves the seconds out when they are zero: the same moment could travel as `2026-12-29T09:30` or as `2026-12-29T09:30:00`, and a prop compared by its text saw a change where there was none. The view contract typed all three as a plain string, so a view could hand any text where a day goes. The address and the form data had no reader for them: each place parsed its own, and a text that was no day failed there.

## Decision

A day, a moment and a time travel as one ISO 8601 text each, and every client types them.

- **The text**, made by `IsoText` (`framework-commons`): a day `2026-12-29`; a moment `2026-12-29T09:30:00`; a time `09:30:00`. The seconds are always written, a fraction only when it is not zero, without trailing zeros (`09:30:15.5`); an `OffsetDateTime` with its offset. Read back, the seconds may be left out (what an `<input type="time">` gives), and a text that is no real day or time (`2026-02-29`, `24:00`) is none: `IsoText.date(text)` answers `null`.
- **The scope** writes its props that way (`ScopeSerializer`).
- **The address**: `CubeIntent.setParameter(name, LocalDate | LocalDateTime | LocalTime)`, and `getParameterAsDate/DateTime/Time(name, byDefault)`, the default for a text that is none.
- **The form data**: `FormParam.asDate(name)`, `asDateTime`, `asTime`; absent, `""` or a text that is none read as `null`. A `FieldProp` may hold one: the writer stores in the view's state the same text it sends ([0127](0127-a-fields-writer-keeps-the-views-state-of-the-field.md)).
- **The view contract**, beside the enums ([0123](0123-a-scopes-enum-keeps-its-constants-in-the-view-contract.md)):
  - TypeScript: branded strings, `IsoDate`, `IsoDateTime`, `IsoTime`, generated in `iso.ts` at the contract's root, each with `of(text)` (the same reading, `null` for none). A view reads them as text and writes only what `of` made.
  - Dart: extension types over `String` in `wire.dart`, with `of(raw)`.
  - Java clients: `String`, since Codename One has no `java.time`.
  - An event's parameter of these types takes `null` (TypeScript `IsoDate | null`, Dart `IsoDate?`).

```java
// keys
var day = intent().getParameterAsDate(P.DAY, null);      // 2026-13-45 → null
intent().setParameter(P.DAY, day);                       // ?cs-day=2026-12-29

// scope
public final Prop<LocalDateTime> madeAt = prop();
public final FieldProp<LocalDate> startsOn = field(FormParam.asDate("startsOn"), null);
```

```tsx
<input type="date" value={scope.startsOn ?? ""}
       onInput={(e) => send.startsOn(IsoDate.of(e.currentTarget.value))} />
```

## Consequences

- A view formats a day in the user's language from its text; the scope carries no format.
- An `Instant` and the legacy `java.util.Date` still go as the plain string they went as.

## Alternatives considered

- **The ISO text, typed as a plain string**: simpler, and a view could again put any text where a day goes, which is what the types are for.
