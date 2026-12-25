# 0096. A schema description ends without a period, and a number is read without the space around it

- **Date:** 2026-12-25
- **Status:** Accepted; amends [0094](0094-a-request-is-read-before-who-asks-and-an-answer-leaves-out-what-it-lacks.md)

## Context

A review of 2026-12-25 of the API found:

- **The descriptions of the document followed two forms.** A schema's ended in a period, a field's did not, and a format was written in the middle of the text ("in Base64, that the client checks", "ISO-8601 (UTC)").
- **`SignedIn.persistentToken` said "absent on a renewal"**, but it is also absent from the answer of a resumed session.
- **A number of the query was read with `String.trim()`**, which takes away only what is at most U+0020. A no-break space around it was refused, where the sign-in and `Codecs.required` take it as space. The image route read its product number and its size the same way.

## Decision

- **No description of a schema or of a field ends in a period.** The format of a value goes in parentheses at the end: "(Base64)", "(ISO-8601, UTC)".
- **The tokens of `SignedIn` say when each comes.** The persistent token comes only on a sign-in with the password, and the server's signature too.
- **A number, a boolean or an enum item of a path or query parameter is read without the white space around it**, by the `Spaces` rule (`isWhitespace || isSpaceChar`), a no-break space included. A text parameter is read as it is. The image route reads its product number and its size by the same rule.

## Consequences

- `ParamTypeTest`; `ImageControllerTest.theNumbers_areReadWithoutTheSpaceAroundThem_aNoBreakSpaceIncluded`.
- `docs/openapi.json` was generated again.
