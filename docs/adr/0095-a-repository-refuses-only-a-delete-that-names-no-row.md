# 0095. A repository refuses only a delete that names no row

- **Date:** 2026-12-25
- **Status:** Accepted; amends [0091](0091-a-refused-delete-leaves-every-row-and-the-store-keeps-one-rule-of-space.md); amended by [0097](0097-the-guard-of-a-delete-reads-the-criterias-own-fields.md)

## Context

A review of 2026-12-25 of the Store found:

- **A product and a user were deleted only by their key**, while purchases and items were deleted by any of their own fields. Which rows a delete may take, and for whom, is decided by the action that asks for it ([0041](0041-presenters-reach-the-server-through-actions.md)); a repository that refuses a delete by name decides it a second time, and differently for each entity.
- **The image cache put an image and took it back** when a drop came between its check and its put: for a moment, another reader could see the old image.
- **A search pattern with an escape that escapes nothing** (`22025`, which PostgreSQL raises) was not one of the states the data guard turns into the request's fault.
- **The throttle's longest login and the width of `USERNAME` in `EN_LOGIN_FAILURE` and `EN_AUTH_NONCE`** were the number 100, written apart from the login's own rule.
- **The catalog's generator listed its languages by hand**, and took `{name,text}` as a type.
- **The texts of the refusals** were written in different forms: some a sentence, some a fragment in lower case.

## Decision

- **A repository refuses only a delete whose criteria set none of the entity's own fields**, for every entity alike: `BaseRepositoryImpl.requireFilter`, with the text `delete of <Entity> without any criterion`. Alternative groups alone are no criterion. A product or a user is deleted by any field that names it.
- **The image cache checks and puts under the lock its drops take**, so a drop either comes before the check, and nothing is put, or after the put, and takes it away.
- **`22025` is an invalid request**: `A search pattern ends with an escape that escapes nothing`.
- **Every width of a login comes from `LoginKey.MAX_LENGTH`**: the throttle's key, and the `USERNAME` columns the baseline makes.
- **The catalog's languages are its folders**: `en-US`, the default, first, then the others by name; a catalog without the default is refused. `{name,text}` is refused: a text declares no type.
- **A refusal is one sentence, starting with a capital letter**, except the criterion's (`criterion: …`) and the delete guard's (`delete of …`), which start with what they name:

| Where | Text |
|---|---|
| A text with half of a surrogate pair | `Text with half of a surrogate pair is no Unicode text` |
| A number that is not finite | `A number must be finite: <value>` |
| `22001` | `A text is longer than its field holds` |
| `22003` | `A number is out of the range its field holds` |
| `22021` | `A text has a character the database does not store` |
| `22025` | `A search pattern ends with an escape that escapes nothing` |
| `23502` | `A required field has no value` |
| `23503`, `23506` | `A reference to a row that does not exist, or a row that is still referenced` |
| `23505` | `A value that is already taken` |
| Any other `23xxx` | `The data refuses the change` |
| A date out of range | `A date is out of the years 1 to 9999: <value>` |
| A pattern ending in its escape | `criterion: a <op> pattern ends with an escape that escapes nothing` |
| A count of values an operator does not take | `criterion: <op> does not accept <n> value(s)` |
| A password that is no verifier | `The password is stored as its SCRAM verifier, never as it is typed` |
| An item's purchase with items | `An item's purchase does not bring its items: ask the purchase for them` |
| A checkout that conflicted and is not found | `The checkout <id> conflicted, and no purchase of the user has it` |

## Consequences

- `AbstractProductRepositoryTest.delete_byAFieldThatIsNotTheKey_takesTheRowsItNames` and `AbstractUserRepositoryTest.delete_byAFieldThatIsNotTheKey_takesTheUsersItNames`; the empty deletes check the new text.
- `DataGuardListenerTest` checks each state the guard turns into the request's fault, `22025` among them; H2 raises none for a pattern, so the state is given to the listener directly.
- `MessagesCatalogTest.theLanguages_areTheCatalogsFolders_theDefaultFirst`; `{when,text}` is refused in `theGeneratorRefusesPlaceholdersOfAnotherTypeInAnotherLanguage`.
