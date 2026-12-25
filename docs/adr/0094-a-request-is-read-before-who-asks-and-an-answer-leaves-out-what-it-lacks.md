# 0094. A request is read before who asks, and an answer leaves out what it lacks

- **Date:** 2026-12-25
- **Status:** Accepted; amends [0090](0090-every-answer-varies-by-origin-and-the-api-says-what-it-sends.md); amended by [0096](0096-a-schema-description-ends-without-a-period-and-a-number-is-read-without-the-space-around-it.md)

## Context

A review of 2026-12-25 of the API found:

- **A token with a dot at its end was read.** `split("\\.")` drops the empty parts at the end, so `h.p.s.` gave three parts.
- **A product's `description` and a receipt line's `productName` went as `null`** when they had none, against the rule that an optional field with no value is left out of the message.
- **The image route answered without the API's headers** (`nosniff`, no framing, no referrer).
- **The documents said `Server-Timing: action;dur=12.5`**, where the server writes three decimals.
- **A persistent sign-in made between the first removal and the commit of a user's change stayed.** After the commit the sessions were ended again, the persistent sign-ins were not.
- **An `X-Request-Id` too long was answered 401 to a call without a token**, as the token was checked first.
- **A purchase line without its product or its quantity was `purchase.INVALID_ITEM`**, the answer of a purchase the Store refuses, where the request itself was malformed.
- **Some descriptions of the document said less than they could.**

## Decision

- **A token is exactly three parts**, empty ones at the end counted (`split("\\.", -1)`).
- **An optional field with no value is left out**: `description` and `productName` too; the document says when each is absent.
- **The image route sets the API's headers on every answer**, a refusal included.
- **The documents show `action;dur=12.345`.**
- **After the commit of a user's change, the persistent sign-ins of the user are removed again**, with the sessions.
- **The request's id is read before anything else**: one longer than 64 is 400 `api.INVALID_INPUT`, before who is asking.
- **A purchase line without its product or its quantity, or a line that is no line, is 400 `api.INVALID_INPUT`**, refused by the line's codec over REST and by the implementation in the process, with the same text. An empty purchase, one with more lines than the most, and a quantity below 1 stay `purchase.INVALID_ITEM`.
- **The document takes the clearer of the two texts** for the error's code and values, the challenge, the credentials, the product, the price, the receipt and its lines, the roles (in alphabetical order, as the server gives them), the tokens and the bodies of the sign-in and the sign-out.

## Consequences

- `JwtUtilTest`; `OptionalFieldsTest`; `ImageControllerTest.everyAnswer_carriesTheHeadersOfTheApi_aRefusalToo`; `IdempotentWritesRestTest.aRequestIdTooLong_isRefused_beforeWhoIsAsking` and `aLineWithoutItsProductOrItsQuantity_isARequestMalformed`; `StoreWorkflowTest.aLineWithoutItsProduct_isARequestMalformed_inTheProcessToo`.
- `docs/openapi.json` was generated again.
