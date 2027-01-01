# 0090. Every answer varies by origin, and the API says what it sends

- **Date:** 2026-12-24
- **Status:** Accepted; amends [0086](0086-the-api-keeps-what-it-is-told-apart.md); amended by [0166](0166-cors-is-the-frameworks-and-an-origin-is-compared-by-its-parts.md)

## Context

A review of 2026-12-24 of the API found:

- **`Vary: Origin` went only on an answer to an allowed origin.** An answer to a request with no `Origin`, or with one refused, carried none, so a cache could give a page of an allowed origin an answer kept for a request that had none, without the CORS headers. The Fetch specification asks for `Vary: Origin` on every answer that changes with the `Origin`, a request without one included.
- **`Codecs.required` let a text of no-break spaces through** as a value.
- **`/openapi.json` carried none of the security headers** every answer of `/api` carries.
- **`server.cors.allowedHosts` was split by hand on commas**, so a TOML list gave entries such as `["a"`.
- **The image route read the first of a repeated `size`**, where an action refuses a repeated single value.
- **The `total` of `Server-Timing` had one decimal**, the `action` three.
- **An optional field without a value went as `null`** (`serverSignature`, `persistentToken` of a renewal), and the document did not say the dates are UTC, how a repeated `productId` is written, or what an error's `message` holds.

## Decision

- **Every answer carries `Vary: Origin` unless the policy is `*`**, with or without an `Origin` in the request, refused or allowed. A `Vary` goes through `Cors.addVary`, which adds after what the answer holds, once, so none takes another's place. With `*` nothing varies, and none goes.
- **A required text is blank when it holds only white space, the no-break spaces included** (`isWhitespace || isSpaceChar`, as a login is trimmed).
- **`/openapi.json` carries the headers of the API**: the framework serves the document (`JavalinApiRoutes.document`) with them (`securityHeaders`): no sniffing, no framing, no referrer, `no-store`.
- **The allowed origins are read as the configuration's other lists** (`AppConfig.getList`): a TOML list, or one comma-separated text, each entry trimmed of its quotes.
- **A repeated `size` is 400 `api.INVALID_INPUT`.**
- **`total;dur` has three decimals**, as `action;dur`.
- **An optional field without a value stays out of the message.** The document says "(UTC)" of the dates, `once each: ?productId=1&productId=2` of `/products/prices`, and of an error's `message`, "What went wrong: the failure's own text, or the detail of a refused request".

## Consequences

- `CorsTest.everyAnswer_variesByOrigin_whenThePolicyIsNotStar_withOrWithoutOne_andAddsToAVaryAlreadyThere` and `allowAll_doesNotVary`; `FailureBodyRestTest.theOpenApiDocument_carriesTheHeadersOfTheApi`; `ApiResponseHeadersTest` with the three decimals; `BlankSignInTest` with no-break spaces; `ImageControllerTest` with a repeated size.
- `docs/openapi.json` was generated again.
