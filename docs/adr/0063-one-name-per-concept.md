# 0063. One name per concept, in every client

- **Date:** 2026-12-23
- **Status:** Accepted

## Context

The same framework is written for other platforms, and a concept that has two names in two places is read as two concepts. Several names here also said less than they could: an application went to a place by `navigate` or by `go`, while its keys said `flip`; `Scope.update()` shared its name with the method a view draws by; `IdempotentCalls` kept answers of writes only; the npm package was named by a scope (`@wdc/...`) no registry holds. A table of the names that differed was drawn up concept by concept, and for each one the name that says it best was chosen.

## Decision

These names change; nothing else does.

| Concept | Was | Is |
|---|---|---|
| Going to a place | `CubeApplication.navigate(place, intent)`, `go(address)`, `go(intent)` | `flip(place, intent)`, `flip(address)`, `flip(intent)`, as `CubeKeys.flip()` |
| The slot in the intent | `CubeIntent.setSlot`/`getSlot` | `setScopeSlot`/`getScopeSlot` |
| One action at a time | `CubeApplication.runExclusively` | `runAction` |
| A redraw of the whole scope | `Scope.update()`, `AbstractPresenter.update()` | `changed()` (the package's own call to the updater is `tellUpdater`) |
| An event's integer value | `FormParam.asInteger` | `asInt` |
| The application's attributes | `attributeMap`, `createAttributeMap` | removed: nothing used them |
| The cap on remote sessions | `RemoteApplicationRegistry.setMaxInstances` | `setMaxSessions` |
| The remote sessions alive | `RemoteApplicationRegistry.size()` | `activeSessionCount()` |
| A remote session's life | `setSessionTimeSpan`, `setTimeSpan`, `DEFAULT_TIME_SPAN` | `setSessionLifeSpan`, `setLifeSpan`, `DEFAULT_LIFE_SPAN` |
| An application's remote support | `RemoteApplication.getSupport()` | `getRemote()` |
| Sending the dirty views | `flushDirtyViewsFromRegistry` | `flushDirtyViews` |
| The client storage's scopes | `RemoteClientStorage.SCOPE_SESSION`, `SCOPE_PERSISTENT`, `SCOPE_PERSISTENT_SECURE` | `SESSION`, `PERSISTENT`, `PERSISTENT_SECURE` |
| The client storage's changes | `drainDeltas`/`restoreDeltas` | `takeChanges`/`putBack` |
| An integer codec | `Codecs.INTEGER` | `Codecs.INT`, as `ParamType.INT` |
| The longest client and request id | `IdempotentCalls.MAX_ID_LENGTH` | `Api.CLIENT_ID_MAX_LENGTH` |
| The answers kept for writes sent again | `IdempotentCalls` | `IdempotentWrites` |
| The sign-in's results | `AuthenticationService.AuthResult`, `.ChallengeResult` | `AuthResult`, `ChallengeResult`, of their own |
| Making a password's verifier | `framework.domain.security.PasswordVerifiers` | `framework.api.security.PasswordVerifiers`, next to the SCRAM it uses |
| A view's state in a remote client | `ViewScope`, `viewScope(vsid)` (React, TeaVM, Flutter) | `ViewBinding`, `viewBinding(vsid)`: it binds a view to its scope, and is no `Scope` |
| The React bridge's stores | `sessionStorage`, `persistentStorage` | `sessionStore`, `persistentStore`, not to be read as the browser's `window.sessionStorage` |
| The text of a page taken over | `REPLACED_MESSAGE`, option `replacedMessage` | `TAKEN_OVER_MESSAGE`, `takenOverMessage`; the close code stays `CLOSE_SESSION_REPLACED` |
| The mark of a reload after `4001`, in the tab | `reloaded_for_4001` | `app_reloaded_for_session` |
| The React bridge's npm package | `@wdc/remote-bridge-react` | `wdc-cube-remote-bridge-react` |

SWT's own dispatch to its worker thread, which hands an action over rather than running it in a turn, was `runAction` as well; it is `submitAction`.

**What stays.** `CubePlace.getName()`: the name of a place is its name, and `getPlaceName()` would say "place" twice. The codecs stay `XxxCodec.CODEC` constants.

## Consequences

- A page of the previous version reloading after a `4001` finds no mark under the new key, and reloads once more.
- An application that read `getSupport()` or set `setMaxInstances` changes those calls; the framework keeps no old name beside the new one.
