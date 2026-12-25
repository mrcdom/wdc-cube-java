# 0091. A refused delete leaves every row, and the Store keeps one rule of space

- **Date:** 2026-12-24
- **Status:** Accepted; amends [0087](0087-the-store-refuses-early-and-names-what-it-keeps.md); amended by [0095](0095-a-repository-refuses-only-a-delete-that-names-no-row.md), where a product or a user is deleted by any of its own fields

## Context

A review of 2026-12-24 of the Store found:

- **A product a purchase holds was deleted on H2 in autocommit.** jOOQ writes `DELETE … RETURNING` on H2 as `select … from old table (delete …)`, and when the foreign key refuses it, the statement fails but the row goes: the items were left naming a product that no longer existed. [0087](0087-the-store-refuses-early-and-names-what-it-keeps.md) had made the delete one statement there.
- **The guard of the deletes of purchases and of items took alternative groups as a criterion.** A group that filters nothing (`withAnyOf(new PurchaseCriteria())`) translates to no condition, and the delete took every purchase and every item. Only code on the server can send one: the codecs refuse `anyOf` on the wire.
- **An item without its product** was refused by the database's constraint, with no message of the Store's.
- **The Home asked past the end of an empty history** stayed on that page.
- **An image written to no product** still dropped the id from the cache.
- **The texts of the deletes of a user and of a product** named no rule (`delete of User without the key (id)`).
- **What a login's key is** (`loginKey`, the longest login, the key's width) lived in the repository and in two scripts, and the price the user types was trimmed by `trim()`, which leaves the no-break spaces.
- **Two catalog keys that give the same accessor** (`cart.title` and `cartTitle`) made generated code that does not compile.

## Decision

- **A product's delete is carried out whole or refused whole, on every database.** On PostgreSQL it is one `DELETE … RETURNING`. Elsewhere the ids are read first, then a plain `DELETE` by them; the images of the products deleted go from the cache after the commit.
- **A delete of purchases or of items needs one of the entity's own fields**; alternative groups alone are no criterion.
- **An item without its product is refused before the database**: `purchase item without the product`.
- **A page past the end is the last one, and with no purchase at all the first.**
- **An image drops its product from the cache only when a row changed.**
- **The texts say the rule**: `a user is deleted by its key (userId)`, `a product is deleted by its key (productId)`.
- **One rule of space for what a person types**: `Spaces` (`framework.commons`) says white space is `isWhitespace || isSpaceChar`, and strips and checks blanks by it. The login key is the domain's (`LoginKey.of`, `LoginKey.MAX_LENGTH`, `LoginKey.COLUMN_WIDTH`), used by the repository, the sign-in, the throttle, the baseline and the scripts that make the column. The price typed, the blank login and a required field of the API go by the same rule.
- **The catalog's generator refuses two keys with the same accessor**, naming both.

## Consequences

- `AbstractProductRepositoryTest.deleteOfAProductAPurchaseHolds_isRefused_andTheProductAndItsImageStay` and `anImageWrittenToNoProduct_dropsNothingFromTheCache`; `deleteWithOnlyAGroupThatFiltersNothing_isRefused` for purchases and items; `insert_ofNoProduct_isRefused_sayingWhy`; `HomePurchasesPanelTest.withNoPurchase_aPagePastTheEnd_isTheFirst`; `MessagesCatalogTest.theGeneratorRefusesTwoKeysThatGiveTheSameAccessor`.
- The ADR [0069](0069-what-the-platform-shapes-and-what-is-kept-on-purpose.md) records the forms of the platform and what is kept on purpose.
