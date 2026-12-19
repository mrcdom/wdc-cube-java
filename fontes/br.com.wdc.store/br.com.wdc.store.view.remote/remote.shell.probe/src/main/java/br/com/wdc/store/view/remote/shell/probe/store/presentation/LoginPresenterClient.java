package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.open.login.LoginScopeContract;

/**
 * Client mirror of {@code LoginPresenter} (classId {@value LoginScopeContract.LoginEmitter#CLASS_ID}).
 * <p>
 * Events: {@link LoginScopeContract.LoginEmitter}; the password goes AES-ciphered.
 */
public class LoginPresenterClient extends StorePresenterClient {

    public static Optional<LoginPresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(LoginScopeContract.LoginEmitter.CLASS_ID, LoginPresenterClient.class);
    }

    public static List<LoginPresenterClient> getAll(HostClient client) {
        return client.presentersByClass(LoginScopeContract.LoginEmitter.CLASS_ID, LoginPresenterClient.class);
    }

    public LoginPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    /**
     * Triggers {@code LoginPresenter.onEnter(userName, password)}.
     * The password is encrypted with the session AES key before transmission.
     */
    public HostResponse onEnter(String userName, String password)
            throws InterruptedException, TimeoutException {
        return send(sink -> new LoginScopeContract.LoginEmitter(sink).onEnter(userName, password));
    }

    // :: Scope accessors

    public String userName() {
        return state().userName();
    }

    public boolean loading() {
        return Boolean.TRUE.equals(state().loading());
    }

    private LoginScopeContract.LoginState state() {
        return new LoginScopeContract.LoginState(values());
    }
}
