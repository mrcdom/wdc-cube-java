package br.com.wdc.store.view.remote.shell.teavm.views.login;

import br.com.wdc.store.presentation.presenter.open.login.LoginScope;
import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.remote.shell.teavm.contract.presenter.open.login.LoginScopeContract;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.login.LoginSharedView;

/**
 * Login view adapter for remote.shell.teavm (remote mode).
 * Delegates rendering to {@link LoginSharedView} and wires remote bridge actions.
 */
public class LoginView extends AbstractRemoteView {

    public static final String VIEW_ID = LoginScopeContract.LoginEmitter.CLASS_ID;

    private final LoginScopeContract.LoginEmitter send = new LoginScopeContract.LoginEmitter(sink);

    private final LoginSharedView shared;
    private final LoginScope adaptedScope = new LoginScope();

    public LoginView(String vsid) {
        super(vsid);

        this.shared = new LoginSharedView();
        this.shared.scopeSupplier = this::adaptScope;
        // The password goes out ciphered with the key of the connection it goes on
        this.shared.onEnter = send::onEnter;
    }

    @Override
    protected VNode render() {
        return shared.render();
    }

    private LoginScope adaptScope() {
        var state = new LoginScopeContract.LoginState(scope().getValues());
        adaptedScope.loading.set(Boolean.TRUE.equals(state.loading()));
        adaptedScope.error.set(error(state.error()));
        adaptedScope.userName.set(state.userName());
        return adaptedScope;
    }
}
