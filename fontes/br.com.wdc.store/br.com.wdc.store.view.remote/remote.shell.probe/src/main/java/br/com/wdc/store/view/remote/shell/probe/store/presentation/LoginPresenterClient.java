package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.AbstractPresenterClient;
import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.StoreViewContract.LoginScope;

/**
 * Client mirror of {@code LoginPresenter} (classId {@value LoginScope#CLASS_ID}).
 * <p>
 * Events: {@link LoginScope}; the password goes AES-ciphered.
 */
public class LoginPresenterClient extends AbstractPresenterClient {

    public static Optional<LoginPresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(LoginScope.CLASS_ID, LoginPresenterClient.class);
    }

    public static List<LoginPresenterClient> getAll(HostClient client) {
        return client.presentersByClass(LoginScope.CLASS_ID, LoginPresenterClient.class);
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
        field(LoginScope.P_USER_NAME, userName);
        field(LoginScope.P_PASSWORD, client.channelKey().encipher(password));
        return submit(LoginScope.ON_ENTER);
    }

    // :: Scope accessors

    public String userName() {
        var s = scope();
        return s != null ? s.getString("userName") : null;
    }

    public boolean loading() {
        var s = scope();
        return s != null && Boolean.TRUE.equals(s.getBoolean("loading"));
    }
}
