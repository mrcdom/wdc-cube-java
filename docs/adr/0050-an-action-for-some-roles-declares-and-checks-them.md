# 0050. An action for some roles declares them and checks them in its implementation

- **Date:** 2026-12-19
- **Status:** Accepted; amended by [0158](0158-the-store-decides-in-the-constructor-and-shows-the-clients-day.md) (the check is the first line of the constructor)

## Context

Every action of the store was for any signed-in user, or public: the roles (ADMIN, CUSTOMER, MANAGER) travelled with the session and no action read them. A reference project has to show the case it leaves to each action — an action only some roles may run, refused to the others — end to end: the server's refusal, its answer over REST, what the screen offers, and a client that asks anyway.

## Decision

**An action that is not for every signed-in user declares the roles that may run it, and its implementation checks them first.**

- The action names its roles in the contract (`ProductPriceUpdate.ROLES = Set.of("ADMIN", "MANAGER")`): any of them may.
- The first line of the implementation's constructor is `context.requireRole(Xxx.ROLES)`, before the call's transaction opens: no user is `api.SESSION_EXPIRED` (401), a user holding none of them is `api.FORBIDDEN` (403). It comes before any lookup, so the user who may not learns nothing about the data either (a product that does not exist is 403 to a customer, not 404). The action lists `Api.Error.FORBIDDEN` among the errors it answers, and `docs/openapi.json` documents the 403.
- The session tells the client the user's roles (`SessionStructs.SessionUser.roles`), and a screen offers only what the user may do (`ProductScope.priceEditable`, from `Subject.holdsAny(ProductPriceUpdate.ROLES)`). That decides nothing: a remote client sends whatever events it likes, and the server checks again. A refusal shows on the screen's error and stops the offer.
- The store's case: `ProductPriceUpdate` (`PUT /products/{productId}/price`), for ADMIN and MANAGER. The seeded `admin` may; `jdoe` and `jroe`, customers, may not.

## Consequences

- The rule of who may run an action is in one place, the action, and both sides read it; the check is on the server.
- A role is still only a name: what it allows is what the actions that name it do.
- Changing a user's roles ends the user's sessions, so a screen that still offers a change the user lost is refused once and stops offering it.
- Tested in the process (`ProductPriceUpdateTest`), over REST (`ProductPriceUpdateRestTest`), on the screen (`ProductPriceEditingTest`), in the compose setup (`check.py`: 403 for a customer, the change made on one instance read on the other) and in the browser (React: offered to the administrator, not to a customer).
