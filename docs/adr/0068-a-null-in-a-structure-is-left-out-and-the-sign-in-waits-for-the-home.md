# 0068. A null in a structure is left out, and the sign-in waits for the Home

- **Date:** 2026-12-23
- **Status:** Accepted

## Context

A comparison with the same framework on another platform found points where the Store and the remote host could do better:

- a structure with public fields left a null field out of the wire, but a record wrote `null`: the generated contract says such a field may be absent, and only the first matched it;
- the login enabled its fields again as soon as the credentials were checked, while the Home was still opening; a second click could start a second sign-in;
- a cart row whose product had already left the cart still asked whether to remove it;
- the text of `api.TOO_MANY_REQUESTS` promised the seconds to wait, which a failure brings only when the server said them (a proxy's 429 does not): without them the text showed its placeholder;
- the Vaadin cart's "Remove" was a text of Vaadin alone, though it says what the cart's other views mean too;
- the contract test found a `CLASS_ID` two scopes shared, but not a scope that declares none: the generator skips it.

## Decision

- **A null component of a record is left out**, as a null field of a class: a structure goes whole and replaces the one before, so a `null` in it says nothing. Only at a scope's top level does a `null` in a patch clear a field.
- **The login stays `loading` until the Home opened, or the sign-in was undone** because it did not.
- **A row whose product left the cart asks nothing**, and removes nothing.
- **`apiError.api.tooManyRequests` promises no seconds**: "Too many requests. Wait a moment and try again." (the sign-in, whose answer carries them, keeps `error.signin.tooManySeconds`).
- **The cart's "Remove" is `cart.remove`**, in `common.json`.
- **`ViewContractTest` refuses a concrete scope without a `CLASS_ID`** (`GenerateViewContract.scopesWithoutClassId()`).

## Consequences

- A record a scope carries in the future goes out as the generated contract describes it.
- The catalog's `common.json` gains `cart.remove` and loses nothing; `vaadin.json` loses `vaadin.remove`.
