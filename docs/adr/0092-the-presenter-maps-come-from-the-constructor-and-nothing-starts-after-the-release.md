# 0092. The presenter maps come from the constructor, and nothing starts after the release

- **Date:** 2026-12-25
- **Status:** Accepted; amends [0088](0088-a-release-settles-every-delivery-and-the-core-keeps-its-public-api.md)

## Context

A review of 2026-12-25 of the core found:

- **A delivery started after the release** was counted, its settle registered and its call started. Its answer went to no one, but the count and the hook `deliveriesSettled()` moved after the application had been released.
- **`createPresenterMap()` was called by the base constructor.** A subclass that overrode it to read one of its own fields found the field without its value, since the subclass's constructor had not run yet.
- **`QueryStringBuilder.append` expanded arrays only**: a `List` went as one value, its `toString()`.
- **`QueryStringParser.parse` took a query of no-break spaces for one to read**, as `StringUtils.isNotBlank` sees them as text.
- **`InMemoryClientStorage` and `ScopeError` had no tests of their own.**

## Decision

- **Nothing starts after the release.** `deliver` checks, under the monitor of the deliveries, that they have not stopped, and returns before counting, registering or starting anything.
- **The maps of the presenters alive come from what the constructor is given.** `CubeApplication(places, presenterMaps)` takes a `Supplier`; `CubeApplication(places)` gives `ConcurrentHashMap::new`. The first map is made there, and one at each navigation's commit and at the release. `createPresenterMap()` stays, `final`, answering what the supplier makes: overriding it was the wrong pattern, so it changes under [0088](0088-a-release-settles-every-delivery-and-the-core-keeps-its-public-api.md)'s rule that a public member changes only when it is wrong.
- **An array or any `Iterable` gives a `name=value` for each value**, in order; a `null` value is left out.
- **A blank query reads nothing**, blank by `Spaces` ([0091](0091-a-refused-delete-leaves-every-row-and-the-store-keeps-one-rule-of-space.md)).
- **An answer to a dialog no longer shown, or of a released owner, republishes the address.** In this core that already held: a dialog's scope has no presenter, and its event runs with `updateHistory()` in its `finally`. A test now says so.

## Consequences

- `DeliveryTest.aDeliveryAfterTheRelease_startsNothing_isNotCounted_andSettlesNothing`; `PresenterMapsTest`; `QueryStringBuilderTest.aListOrAnyIterable_givesANameValueForEachValue_inOrder`; `QueryStringParserTest.aQueryOfNoBreakSpacesOnly_readsNothing`; `DialogsTest.anAnswerToADialogNoLongerShown_orOfAReleasedOwner_republishesTheAddress`; `InMemoryClientStorageTest`; `ScopeErrorTest`.
- A host that overrode `createPresenterMap()` passes its supplier to the constructor instead.
