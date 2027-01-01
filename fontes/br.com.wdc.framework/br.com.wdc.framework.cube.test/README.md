# cube.test

Test support for presenters, with no view and no server (ADR 0107). For an application's test scope:

```xml
<dependency>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-cube-test</artifactId>
    <scope>test</scope>
</dependency>
```

## The test application

The application under test installs a `TestHost` as its client:

```java
public class PetShopTestApplication extends PetShopApplication {

    public final TestHost host = new TestHost(this);

    private final TestViews<ViewMock> views = new TestViews<ViewMock>()
            .register(LoginScope.class, LoginViewMock::new)
            .register(ShellScope.class, ShellViewMock::new);

    public PetShopTestApplication(ActionsOf actions) {
        super(actions);
        this.useHost(this.host);
    }

    public ViewMock viewOf(Scope scope) {
        return this.views.viewOf(scope);
    }
}
```

## What a test does

```java
var app = new PetShopTestApplication(actions);
app.host.startAt("pets?pt-unit=2");              // the history's first entry, and the application goes there

new PetKeys(app).withPetId(7L)
        .flip();                                 // a new entry
assertEquals("pet?pt-id=7", app.host.history().current());
app.host.back();                                 // the browser's Back

app.host.hold();                                 // the calls off the turn wait: answers and reports alike
new PetKeys(app).withPetId(8L)
        .flip();
app.host.runHeldOffTurn(0);                      // one, off the turn; or runHeld(i) on this thread, runAllHeld()

TestDialogs.answer(app.getDialogs(), true);      // the confirmation on screen; closeAlert for an alert
```

## Classes

| Class | Responsibility |
|-------|----------------|
| `TestHost` | The client of an application under test (`ClientHost`): the calls off the turn of the actions run at once, or after `hold()` wait for the test (`runHeld`, `runHeldOffTurn`, `runAllHeld`, `heldCount`); the history (`history()`, `startAt`, `back`); each scope on show written as the remote host writes it, when a navigation is accepted and after each action, so one that could not go to a client fails the test, naming the prop (ADR 0167); the storages in memory; the client's address the test sets (`withClientAddress`); a ciphered value read back by the decipher the test gives (`new TestHost(app, decipher)`), or taken as it came; the clock's instant fixed at `NOW` in the zone of the client, `LOCALE` (`en-US`, UTC) unless the test sets another, which the actions run in the process share; a held call that fails fails the test, and `runAllHeld` runs only those not started yet. A file the user chose is one the test keeps on the application (`app.keepClientFile`) |
| `TestHistory` | The entries, the current one and what each publication did (`PUSH`, `REPLACE`, `BACK`): an address that is the current one is no change; one that replaces goes back to the entry before when it is that address (ADR 0102) |
| `TestViews` | The view of each scope, made by the factory of its class the first time a test asks for it; weak on the scope |
| `TestDialogs` | The confirmation or the alert on screen (`confirm`, `alert`), answered or closed as the user would (`answer`, `closeAlert`); another dialog, or none, fails the test |
