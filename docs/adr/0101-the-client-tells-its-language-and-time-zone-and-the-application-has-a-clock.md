# 0101. The client tells its language and time zone, and the application has a clock

- **Date:** 2026-12-25
- **Status:** Accepted; amended by [0128](0128-the-actions-a-presentation-runs-in-its-process-run-at-its-clock.md)

## Context

The presentation shows dates, "today", and texts in a language. Where the presenters run on the server, the server knew neither the client's language nor its time zone: a remote view showed the server's day, and an action that answered a text or a date had only the server's defaults. An application that keeps the user's preferred language had nowhere to put it in front of the client's. And a presenter that asked for "now" could not be tested on a fixed day.

## Decision

- **The client's language and time zone are a portable record,** `ClientLocale(language, timeZone)` in `framework.commons.locale`: a BCP 47 tag (or an `Accept-Language` list) and an IANA zone or an offset (`-03:00`). A value that is blank, or longer than 256 characters, is none (`null`); `ClientLocale.UNKNOWN` knows neither. `or(other)` fills what one lacks from the other; `zoneOr(fallback)` is the zone, or the fallback when the value is none or no zone.
- **The remote client tells them in the message,** in a field of its own, `"locale": {"language", "timeZone"}`:
  - in the first message after each handshake, with the `storage`, and again in the next message after either value changes; never in the handshake; a value the client does not know is left out, and so is the field when it knows neither;
  - each bridge reads them before each message: the browser's `navigator.language` and `Intl.DateTimeFormat().resolvedOptions().timeZone` (TypeScript, TeaVM), the JVM's default locale and zone (the Java bridge), the platform's locale and its offset from UTC now (Flutter, which knows no IANA zone), the device's (Codename One); an application gives its own reader (`BridgeOptions.locale`, `HostClient.Options.withLocale`, `CoordinatorConfig.locale`, `ScopeCoordinator.locale`);
  - not ciphered: they are no secret.
- **The application has them,** `CubeApplication.clientLocale()`. The remote host sets them from the message, before anything else in it runs (`setClientLocale`); a local host (a desktop, a server-side web framework) sets its own. A value told alone changes that one. The comparison, the change and `clientLocaleChanged(previous)`, which a change runs once, are one action of the application, so an action in progress keeps the language it started with: an application that keeps the user's preference overrides it, or decides what its actions are told.
- **The application has a clock,** `clock()`: the system's, in the client's zone (the system's zone when it told none or no zone); `setClock(Clock.fixed(...))` fixes it for a test, `setClock(null)` gives it back.
- **Actions are told them.** The runner of an application's actions takes a reader of the locale: `HttpActionRunner(http, session, locale)` sends `Accept-Language` and `X-Time-Zone` (`Api.TIME_ZONE_HEADER`) on each call; `LocalActionRunner(..., locale)` passes them to the invoker. The application decides what its runner reads: the client's (`app::clientLocale`) or the user's stored preference.
- **The server resolves them** in `ApiContext`: `language()`, among the languages the server speaks (`ApiInvoker.setLocales(ApiLocales.of("en-US", "pt-BR"))`) — the `Accept-Language` read by its weights (`q`; equal weights in their order; `q=0`, `*` and what is no tag left out), the first the server speaks exactly, else the first of the same base language (`pt-PT` → `pt-BR`), else the server's default; with no languages listed, the client's first; `zone()`, the client's when it is a zone, else the server's default; `clock()`, the server's clock in that zone (`ApiLocales.withClock` fixes it for a test), and `today()`. A public call without a session gets the request's values; a missing value, the server's default.

## Consequences

- The protocol's message gains an optional field; a host that does not read it ignores it. Conformance: `host/11-locale.json` (the application has the values from the first message; a later change; a value told alone) and `client/25-locale.json` (in the first message after each handshake, never in the handshake, again after a change, not in between), run by the host and by every client (TypeScript, Java, TeaVM, Flutter). The conformance application's event `3` shows what it was told.
- These values are the client's input, like its address: they decide what the user is shown (the language of a text, the day "today" is), never what the user may do. An action does not authorize by them.
- The Store's actions are told the client's language among its catalog's (`StoreMessages.LANGUAGES`); its applications tell theirs: the browser's in teavm.web and the remote shells, the page's in Vaadin (its zone once the page tells it), the desktop's in SWT.
