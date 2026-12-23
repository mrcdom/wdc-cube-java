package br.com.wdc.store.presentation.presenter;

import java.util.Objects;

import org.apache.commons.lang3.StringUtils;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.ScopeSlot;
import br.com.wdc.store.api.session.SessionQuery;
import br.com.wdc.store.api.session.SessionStructs.SessionUser;
import br.com.wdc.store.presentation.StorageKeys;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.presentation.presenter.open.login.structs.Subject;
import br.com.wdc.store.presentation.presenter.restricted.RestrictedKeys;

public class RootPresenter extends AbstractCubePresenter<StoreApplication, RootScope> {

    // :: Public Class Fields

    private static final Log LOG = Log.getLogger(RootPresenter.class);

    // :: Internal Instance Fields

    private final ScopeSlot contentSlot;

    // :: Constructor

    public RootPresenter(StoreApplication app) {
        super(app, app.getRootScope());
        this.contentSlot = this::setContent;
    }

    // :: Cube API

    @Override
    public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
        if (initialization) {
            tryAutoLogin();
        }

        if (deepest) {
            // The root has no screen of its own: the restricted area decides (the home, or the login without a user)
            new RestrictedKeys(this.app, intent).flip();
            return false;
        }
        new RootKeys(this.app, intent).withParentSlot(this.contentSlot);

        return true;
    }

    /**
     * Signs in with the token a sign-in left to be remembered, if there is one: the user skips the login screen. Called
     * once, when the application starts. A token no longer good is forgotten; a server that cannot be reached leaves
     * it for the next start.
     */
    private void tryAutoLogin() {
        var token = this.app.clientPersistentStore().secure().get(StorageKeys.AUTH_TOKEN);
        if (StringUtils.isBlank(token)) {
            return;
        }

        SessionUser user;
        try {
            user = this.app.getSession().resume(token);
        } catch (RuntimeException caught) {
            LOG.warn("Auto-login failed: {}", caught.toString());
            return;
        }
        if (user == null) {
            LOG.info("Auto-login failed: invalid or expired token");
            this.app.clientPersistentStore().secure().remove(StorageKeys.AUTH_TOKEN);
            return;
        }
        this.app.setSubject(Subject.of(user));
        LOG.info("Auto-login successful for user: {}", user.id());
    }

    // :: The user changed

    /**
     * Signs the user out unless their session still stands, as the same user: for when the user's sessions were ended —
     * the password, the roles or the login changed, or the user was deleted — or such a notice may have been missed. A
     * server that cannot be reached leaves the user signed in: the next action tells.
     */
    public void signOutIfChanged() {
        var subject = this.app.getSubject();
        if (subject == null) {
            return;
        }
        SessionUser now;
        try {
            now = this.app.actions()
                    .run(new SessionQuery())
                    .user();
        } catch (ApiException refused) {
            if (!refused.is(Api.Error.SESSION_EXPIRED)) {
                LOG.warn("The signed-in user could not be checked: {}", refused.getMessage());
                return;
            }
            now = null;
        } catch (RuntimeException unreachable) {
            LOG.warn("The signed-in user could not be checked: {}", unreachable.toString());
            return;
        }
        if (now == null || !Objects.equals(now.id(), subject.getId())) {
            this.app.expireSession();
        }
    }

    @Override
    public void publishParameters(CubeIntent intent) {
        // NOOP
    }

    // :: Slots

    private void setContent(Scope content) {
        this.scope.content.set(content);
    }

}
