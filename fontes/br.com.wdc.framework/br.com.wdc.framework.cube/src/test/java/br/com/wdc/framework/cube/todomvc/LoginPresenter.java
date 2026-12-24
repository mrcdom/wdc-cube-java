package br.com.wdc.framework.cube.todomvc;

import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.CubeIntent;

/** {@code /login?next=…}: signs in and goes back to {@code next}. */
final class LoginPresenter extends AbstractCubePresenter<TodoApp, LoginScope> {

    LoginPresenter(TodoApp app) {
        super(app, new LoginScope());
        this.scope.onSignIn = actionOf(this::signIn);
    }

    @Override
    public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
        var keys = new LoginKeys(app, intent);
        this.scope.next.set(keys.next());
        keys.parentSlot().setScope(this.scope);
        app.faults.checkApply("login");
        return true;
    }

    @Override
    public void publishParameters(CubeIntent intent) {
        new LoginKeys(app, intent).withNext(this.scope.next.get());
    }

    private void signIn(String user) {
        app.session.signIn(user, app.clock.now());
        var next = this.scope.next.get();
        if (next != null) {
            app.flip(next);
        } else {
            new ListsKeys(app).flip();
        }
    }

    @Override
    public void release() {
        app.faults.checkRelease("login");
    }
}
