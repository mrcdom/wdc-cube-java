# 0083. The Store does what it says, on the way out and at the edges

- **Date:** 2026-12-24
- **Status:** Accepted; its point on a presenter offered no slot is superseded by [0084](0084-a-presenters-slot-is-required-and-the-core-holds-at-its-edges.md): the slot is required, and its absence fails naming the place

## Context

A review of 2026-12-24 of the Store found:

- **Deleting the purchases of a product deleted none.** The items went first, and the purchases were then chosen by an item of the product, which no longer existed.
- **Signing out from a screen inside the Home loaded a page of purchases**: going back to the Home's own panels reloads them, and the session was still open.
- **A user's stamp separated its parts with a NUL byte**, so a login or a role holding one could shift text between parts and give the same stamp.
- **The seed did not check its inserts**: a row that did not go in left a database half seeded that answered as if whole.
- **A presenter offered no slot to show in** (`parentSlot()` is `null`) answered the navigation as accepted, the login, or failed on a `NullPointerException`, the cart, the product and the receipt.
- **Some tests of the guards' places, the cart's rows, the Home's purchases panel and the slots were missing.**
- **The views rounded prices differently:** SWT and Vaadin with a currency format, which rounds a tie to even, Flutter and React with the value's own formatting, and TeaVM and Codename One to the cent half up.
- **A first start of two instances at once** is protected only in the migration steps, which take a lock: creating the other tables and seeding are not.

## Decision

- **A delete by criteria resolves the purchases' keys first**, then deletes their items and them, by key, a thousand at a time.
- **The Home ends the session before it leaves its content**, so a signed-out user loads nothing.
- **The stamp prefixes each part with its length in bytes.** A persistent sign-in kept with the earlier stamp no longer matches: it is refused once, and the user signs in again.
- **The seed checks every insert and every price it writes**, and stops on the first that does not go in.
- **Every presenter refuses a navigation with no slot** (`applyParameters` answers `false`), and the navigation is undone.
- **The missing tests are added:** `GuardPlacesTest`, `OwnerSlotTest`, `CartRowsTest`, `HomePurchasesPanelTest`.
- **Every view rounds a price to the cent half up** (`Math.round(value * 100)`) before formatting it.
- **The first start of two instances stays as it is:** the instances of a deployment start one after the other, or over a database already made. Protecting the creation of the tables and the seed is left for when a deployment needs it.

## Consequences

- An administrator's delete of a product's purchases removes them.
- Persistent sign-ins made before this change end once.
- A seed that fails says which row, instead of leaving a database that looks whole.
- Prices read the same in every view, ties included.

## Alternatives considered

- **Deleting the purchases before their items:** the items' foreign key refuses it.
- **Keeping the NUL separator and refusing logins that hold one:** it guards one character, where a length guards them all.
