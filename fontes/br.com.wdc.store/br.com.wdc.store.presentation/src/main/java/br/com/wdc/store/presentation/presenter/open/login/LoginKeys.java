package br.com.wdc.store.presentation.presenter.open.login;

import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.CubePlace;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.presentation.presenter.open.OpenKeys;

/**
 * The keys of the login place. See {@link RootKeys}.
 */
public final class LoginKeys extends OpenKeys {

    public static final String PREFIX = "lg";

    public static final CubePlace PLACE = OpenKeys.PLACE.child("login", LoginPresenter::new);

    private static final class A {
        /** Set when the session ended without the user asking: the login tells the user why they are back. */
        static final String SESSION_EXPIRED = PREFIX + "-session-expired";
    }

    public LoginKeys(StoreApplication app) {
        this(app, null);
    }

    public LoginKeys(StoreApplication app, CubeIntent intent) {
        super(app, intent, PLACE);
    }

    /** Whether the user comes back to the login because the session ended (not from the address). */
    public boolean sessionExpired() {
        return Boolean.TRUE.equals(intent().getAttribute(A.SESSION_EXPIRED));
    }

    public LoginKeys withSessionExpired(boolean expired) {
        intent().setAttribute(A.SESSION_EXPIRED, expired ? Boolean.TRUE : null);
        return this;
    }
}
