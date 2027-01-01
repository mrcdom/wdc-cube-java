# cube.session

A cube application with a signed-in user: the session of its API, which every action of its presenters goes with, the user it answers as, the persistent sign-in, and the cycle of a session with hooks for what is the application's own ([ADR 0105](../../../docs/adr/0105-sign-in-and-sessions-are-modules-of-the-framework.md)). It runs wherever the presenters run, the browser included.

```xml
<dependency>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-cube-session</artifactId>
</dependency>
```

It depends on `framework-cube` and `framework-api` (for `UserSession` and the session actions); the server side of the sign-in is [`framework-auth`](../br.com.wdc.framework.auth/README.md).

## The application

The application extends `SessionApplication`, names the key its persistent token is kept under, and takes what makes its runner of actions from its host:

```java
public abstract class StoreApplication extends SessionApplication {

    protected StoreApplication(ActionsOf actionsOf) {
        super(PLACES, StorageKeys.AUTH_TOKEN, actionsOf);
    }

    @Override
    protected void sessionStarted(SessionUser user) {
        this.setSubject(Subject.of(user));
    }

    @Override
    protected void sessionEnded(SessionEnd how) {
        this.setSubject(null);
        switch (how) {
            case SIGNED_OUT -> this.clientSessionStore()
                    .remove(StorageKeys.CART);
            case LOST -> new LoginKeys(this)
                    .withSessionExpired(true)
                    .flip();
            case UNDONE -> {
                // the saved cart stays
            }
        }
    }
}
```

Each host gives its `ActionsOf`: `StoreApiImpls::actions` where the presenters run on the server (in the process), an `HttpActionRunner` in the browser (over REST).

## The cycle

| Call | Who calls it | Does |
|------|--------------|------|
| `getSession().signIn(login, password)` | the login presenter | SCRAM sign-in; answers the user and the persistent token |
| `startSession(user, persistentToken)` | the login presenter, after the sign-in | keeps the user and the token, then `sessionStarted`; once the application ended, before or during the hook, keeps nothing (`sessionEnded(UNDONE)` when the hook ran) and ends on the server the persistent sign-in the new sign-in made |
| `resumeSession()` | the root presenter, on its first navigation | signs in again with the kept token, once per run, only without a user |
| `undoSignIn()` | the login presenter, when the session could not start or the first screen could not open | forgets the user, `sessionEnded(UNDONE)`, ends the session on the server; after the release, only forgets the user |
| `endSession()` | the presenter the user signs out from (the Home) | forgets the user, `sessionEnded(SIGNED_OUT)`, ends the session and the persistent sign-in |
| `sessionLost()` | the runner of `actions()`, when an action that needs the session is refused with `SESSION_EXPIRED` | forgets the user and the token, then `sessionEnded(LOST)` |

## Classes and members

| Member | Responsibility |
|--------|----------------|
| `SessionApplication` | `extends CubeApplication`: holds the `UserSession`, the user (`user()`), the token key |
| `ActionsOf` | Makes the runner of actions for the session, the client's address, its locale and the application's clock, each asked at every call; a runner in the process runs each action at that clock, one over REST leaves it to the server |
| `SessionEnd` | How a session ended: `UNDONE`, `SIGNED_OUT`, `LOST` |
| `actions()` | The runner of the presenters' actions, with the session; an action that needs it refused with `SESSION_EXPIRED` loses it before the presenter gets the refusal ([ADR 0138](../../../docs/adr/0138-a-session-the-server-lost-is-seen-by-the-runner-of-the-actions.md)) |
| `sessionStarted(user)`, `sessionEnded(how)`, `userRenewed(user)` | The hooks; nothing unless overridden. `userRenewed` runs in a turn of the actions when a renewal answers new roles |
| `endedTheSession(caught)` | For `alertUnexpectedError`: whether `caught` is a `SESSION_EXPIRED` refusal (the session is lost already), so it shows nothing else |
| `release()` | Releases the presenters, then closes the API session; the persistent sign-in stays |

## Rules

- The session's answer carries the user's id, name and roles only. Anything else about the user is read with an action of the application's, in `sessionStarted`.
- The persistent token lives in the client's secure persistent storage, under the key the application names.
- `sessionEnded` sees `user()` already `null`.

## See also

- [Securing an application](../docs/security-guide.md#sign-in-and-sessions-ready-made): the presentation side of the sign-in
- [Putting an application together](../docs/hosting-guide.md): each host's `ActionsOf`
- [Testing an application](../docs/testing-guide.md): signing in from a presenter test
