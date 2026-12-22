package br.com.wdc.store.presentation.presenter;

import java.util.Objects;

import org.apache.commons.lang3.StringUtils;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.Dialogs;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.ScopeSlot;
import br.com.wdc.store.api.session.SessionQuery;
import br.com.wdc.store.api.session.SessionStructs.SessionUser;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.presentation.ApiErrorMessages;
import br.com.wdc.store.presentation.StorageKeys;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.presentation.presenter.open.login.structs.Subject;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeKeys;

public class RootPresenter extends AbstractCubePresenter<StoreApplication, RootScope> {

    // :: Public Class Fields

    private static final Log LOG = Log.getLogger(RootPresenter.class);

    // :: Public Instance Fields


    // :: Internal Instance Fields

    private final ScopeSlot contentSlot;

    private final Dialogs<Message> dialogs;

    // :: Constructor

    public RootPresenter(StoreApplication app) {
        super(app, new RootScope());
        this.contentSlot = this::setContent;
        this.dialogs = new Dialogs<>(app, this.scope.dialog::set);
    }

    /** The application's confirmations and alerts, drawn over the content. */
    public Dialogs<Message> getDialogs() {
        return this.dialogs;
    }

    // :: Cube API

    @Override
    public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
        if (initialization) {
            tryAutoLogin();
        }

        if (deepest) {
            // The root has no screen of its own: it goes on to the home (which sends to the login when there is no user)
            new HomeKeys(this.app, intent).flip();
            return false;
        } else {
            // Does not accept changing user id at URL
            var keys = new RootKeys(this.app, intent);
            if (this.app.getSubject() != null) {
                keys.withUserId(this.app.getSubject().getId());
            }
            keys.withParentSlot(this.contentSlot);
        }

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
            now = new SessionQuery()
                    .run(this.app.getSession())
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
            expireSession();
        }
    }

    /**
     * The session ended: the user is forgotten — with the cart and the persistent token — and the login shown, saying
     * so. What a client app does when the server refuses its session.
     */
    public void expireSession() {
        if (this.app.getSession().isClosed()) {
            return; // the application ended: there is no one to tell, and what the client keeps stays
        }
        this.app.clientSessionStore()
                .remove(StorageKeys.CART);
        this.app.clientPersistentStore()
                .secure()
                .remove(StorageKeys.AUTH_TOKEN);
        this.app.setSubject(null);
        this.app.getSession().signOut();
        new LoginKeys(this.app).flip();
        this.scope.errorMessage.set(Messages.errorSigninSessionEnded());
        // the same message again is still a new alert: set alone would not redraw it
        this.scope.errorMessage.touch();
        LOG.info("Signed out: the session ended");
    }

    @Override
    public void publishParameters(CubeIntent intent) {
        if (this.app.getSubject() != null) {
            new RootKeys(this.app, intent)
                    .withUserId(this.app.getSubject().getId());
        }
    }

    // :: Messages

    public void alertUnexpectedError(String message, Exception caught) {
        this.alertUnexpectedError(LOG, message, caught);
    }

    /**
     * Shows an unexpected error: an action's failure by the text of its code ({@link ApiErrorMessages}), any other by
     * its cause ({@code error.unexpectedWithCause}), translated by the view; {@code message}, the code's own
     * description of what failed, goes to the log only. An action refused because the session ended signs out.
     */
    public void alertUnexpectedError(Log logger, String message, Throwable caught) {
        var failure = apiFailureOf(caught);
        if (failure != null && failure.is(Api.Error.SESSION_EXPIRED)) {
            // the session ended (its user changed, or it was signed out elsewhere): sign out, whatever was asked
            (logger != null ? logger : LOG).info("{}: the session ended", message);
            this.expireSession();
            return;
        }
        if (failure != null) {
            this.scope.errorMessage.set(ApiErrorMessages.of(failure));
        } else if (StringUtils.isBlank(caught.getMessage())) {
            this.scope.errorMessage.set(Messages.errorUnexpected());
        } else {
            this.scope.errorMessage.set(Messages.errorUnexpectedWithCause(caught.getMessage()));
        }
        // The same message again is still a new error: the count tells the view to show it again
        this.scope.errorSeq.set(this.scope.errorSeq.get() + 1);
        (logger != null ? logger : LOG).error(message, caught);
    }

    /** The action's failure behind {@code caught}, or {@code null} when it is none. */
    private static ApiException apiFailureOf(Throwable caught) {
        for (var cause = caught; cause != null; cause = cause.getCause()) {
            if (cause instanceof ApiException failure) {
                return failure;
            }
        }
        return null;
    }

    // :: Slots

    private void setContent(Scope content) {
        this.scope.content.set(content);
    }

}
