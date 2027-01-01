# 0141. A form value that is no day is the client's mistake

- **Date:** 2026-12-30
- **Status:** Accepted; amends [0131](0131-a-day-a-moment-and-a-time-are-iso-text-typed-in-every-client.md)

## Context

[0131](0131-a-day-a-moment-and-a-time-are-iso-text-typed-in-every-client.md) read a form value that is no real day, moment or time (`2026-13-45`, `25:00`) as `null`, as the address does. But the two do not come from the same hand. The address is the user's to type and keep, so what no constant or day has falls back to the default. The form data comes from the view's typed sender, which sends an `IsoDate` (`IsoDateTime`, `IsoTime`) made by `of(text)`, or none: a text that is no day is a defect of the view, as a name its enum does not have already is ([0123](0123-a-scopes-enum-keeps-its-constants-in-the-view-contract.md)). Read as `null`, it looked like the user had cleared the field.

## Decision

- **`FormParam.asDate`, `asDateTime` and `asTime` refuse a text that is no day, moment or time**: the value does not decode, a `ClientInputException`, as for `asEnum`. Absent, `null` and `""` still read as `null`: none.
- **The address stays tolerant**: `getParameterAsDate/DateTime/Time(name, byDefault)` read a text that is no day as the default.

## Consequences

- A view that sends a text it did not make with `of(text)` is told at once, instead of the presenter seeing an empty field.
- A field of a day whose text the user is still typing goes as none until it is a day: the typed sender's `of(text)` answers `null` for it, so nothing changes for the user.

## Alternatives considered

- **Keep reading it as `null`** ([0131](0131-a-day-a-moment-and-a-time-are-iso-text-typed-in-every-client.md)): a defect of the view would pass for a choice of the user.
