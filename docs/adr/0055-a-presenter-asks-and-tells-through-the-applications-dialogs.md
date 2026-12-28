# 0055. A presenter asks and tells through the application's dialogs, one at a time

- **Date:** 2026-12-21
- **Status:** Accepted; amends [0038](0038-the-cart-buys-at-the-total-it-shows.md) (a changed total is a warning the user closes, not the cart's error); amended by [0064](0064-the-application-holds-its-places-root-scope-and-dialogs.md) (the application, not the root presenter, makes the `Dialogs`)

## Context

A presenter could tell the user something only in its own scope: an error shown next to what failed ([ADR 0047](0047-the-error-a-scope-shows-is-one-prop.md)), or the root's toast for an unexpected error. To ask before doing what cannot be taken back (removing an item from the cart, signing out, which empties the cart, changing a product's price) there was nothing: `CubeApplication.await` waits inside one action for an answer another action gives, which would hold the turn of the actions while the user thinks. There was no notice the user must close before going on, either.

What a dialog must not do: lose an answer because another dialog replaced it, answer a presenter that is gone, outlive the screen it was asked on, or count a double click twice.

## Decision

**`framework.cube` has `Dialogs<M>`, with `ConfirmScope<M>` and `AlertScope<M>`.** `M` is the application's message type, as in `ScopeError<M>`.

- `ConfirmScope` has a `title` (optional), a `message`, and the events `onYes` (1) and `onNo` (2). Closing it any other way is no.
- `AlertScope` has a `severity` (`AlertSeverity`: `INFO`, `SUCCESS`, `WARNING`, `ERROR`), a `title` (optional), a `message`, and the event `onClose` (1), sent however it is closed.
- Both have a `CLASS_ID` of their own; the generated view contract carries them, with `M` as the Store's `Message`.

**The application makes one `Dialogs`, with where its scope goes.** In the Store, the root presenter makes it over a kept prop of its scope, `RootScope.dialog`, and `StoreApplication.getDialogs()` gives it:

```java
this.dialogs = new Dialogs<>(app, this.scope.dialog::set);

this.app.getDialogs()
        .confirm(this, Messages.cartRemoveQuestion(name), this::removeAnswered);
this.app.getDialogs()
        .alert(this, AlertSeverity.SUCCESS, Messages.productPriceChanged(name, price));
```

**Asking does not wait.** The action that asks ends. The answer comes in a turn of its own, the turn of the event the view sends, guarded as an action of the presenter that asked: a failure reaches its `onActionFailure`, and the address is republished. The dialog leaves the screen before the answer runs, so the answer may ask again.

**One dialog at a time**, the others waiting in the order they were asked for; answering one shows the next.

**A dialog goes with the screen it was asked on.** Each navigation the application accepts takes away, unanswered, every dialog asked before it: the user went somewhere else, Back included, even when the presenter that asked stays. A dialog asked inside a navigation waits for it to be accepted (`afterCommit`); one asked in a navigation that fails asks nothing, and the prop is kept, so a failed navigation does not bring a dialog back. A released presenter gets no answer.

**An answer counts once.** An answer to a dialog no longer on screen is ignored: a double click, or a stale view.

**Each view technology draws them.** React, Flutter, the TeaVM remote shell, teavm.web, SWT (local and remote), Vaadin and Codename One register both scopes in their catalogs and draw `RootScope.dialog` over the content. Closing it another way than by its buttons (Escape, a tap outside it, the device's Back key on Android) answers no to a confirm and closes an alert. The title, when the presenter gives none, is the view's own: `dialog.confirmTitle`, or `dialog.alertTitleInfo`, `…Success`, `…Warning`, `…Error`.

**The Store uses them in four places:**

- removing an item from the cart is confirmed first, naming it;
- signing out is confirmed first, since it empties the cart;
- a new price is confirmed with the old and the new price, then a success alert says it is recorded; the change goes on only while that product is on screen;
- a purchase refused because the prices changed is a warning alert, instead of the cart's error: the user looks at the new total before buying again.

## Consequences

- Nothing a presenter asks is lost without a reason: a dialog is answered, or it goes away with the screen it was asked on.
- The question and the action it guards are two steps, and the answer reads the screen as it is when it comes: an item already gone is not removed twice; a price is changed only for the product that is still shown.
- A notice meant for the next screen has to be asked by that screen's presenter, or inside the navigation that leads there: one asked before an action navigates is taken away by that navigation.
- A test answers the dialog on screen as the user would (`StoreApplicationMock.answer(yes)`, `closeAlert()`); flows that remove an item, sign out or change a price take one step more, and so do the probe's scenarios.

## Alternatives considered

- **Wait for the answer in the asking action, with `CubeApplication.await`:** the code reads in one line, but the action holds what it read of the screen while the user thinks, and a navigation or a release would have to cancel it in the middle. `await` stays for a wait that is part of one action's work; a question the user may never answer is a dialog.
- **A new dialog replaces the one on screen:** simpler, but it loses an answer or answers for the user, and a notice could leave before it is read.
- **The dialogs in the Store only:** less public API, but every application would write the same queue, the same rule for leaving the screen and the same guard against a second answer.
