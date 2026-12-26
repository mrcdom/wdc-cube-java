# 0108. The intent names where the navigation goes

- **Date:** 2026-12-26
- **Status:** Accepted

## Context

A navigation walks the path from the root down to its target, and hands each presenter on the way the same intent. It set the intent's place to each step in turn, so a guard above several places (a store area that sends whoever is not signed in to the sign-in) read its own place there, never the one asked for: it could not hand the refused address to the sign-in, which would take the user there after signing in. Each presenter already knows its own place.

## Decision

**The intent's place is the navigation's target, for every step.**

1. The navigation sets the intent's place to its target once, when it starts, and leaves it there. `intent.toString()` is the address the navigation goes to, as `app.flip(String)` takes it.
2. `intent.goesThrough(place)` says whether the place is the intent's place or one above it. A place appears once in a path, so a presenter asks for one place instead of comparing with each place below it.
3. A redirect is a navigation of its own: its intent names where the redirect goes. A guard reads the intent before it redirects, so what it hands on is the address it refuses.

```java
// the guard's applyParameters
if (!signedIn) {
    var next = intent.getPlace() == StoreKeys.PLACE ? null : intent.toString();
    new SignInKeys(this.app)
            .withNext(next)
            .flipReplacing();
    return false;
}
```

Reading the intent's place and address takes no parameter name, so it needs no keys class.

## Consequences

- A guard hands the sign-in the address it refused, place and parameters, and the sign-in goes there later with `app.flip(next)`.
- A shell can tell which of its sections the navigation goes to with `goesThrough`.
