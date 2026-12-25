package br.com.wdc.store.presentation;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import org.apache.commons.lang3.StringUtils;

import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;

import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.CubePlace;
import br.com.wdc.framework.cube.Dialogs;
import br.com.wdc.store.api.session.SessionStructs.SessionUser;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.presentation.presenter.RootKeys;
import br.com.wdc.store.presentation.presenter.RootPresenter;
import br.com.wdc.store.presentation.presenter.RootScope;
import br.com.wdc.store.presentation.presenter.open.OpenKeys;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.presentation.presenter.open.login.structs.Subject;
import br.com.wdc.store.presentation.presenter.restricted.RestrictedKeys;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartKeys;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartManager;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeKeys;
import br.com.wdc.store.presentation.presenter.restricted.products.ProductKeys;
import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptKeys;

public abstract class StoreApplication extends CubeApplication {

	private static final Log LOG = Log.getLogger(StoreApplication.class);

	/**
	 * Every place of the application, declared by its keys class: what an address can name ({@code PlaceKeysTest}
	 * checks no keys class is missing).
	 */
	public static final List<CubePlace> PLACES = List.of(
			RootKeys.PLACE,
			OpenKeys.PLACE,
			LoginKeys.PLACE,
			RestrictedKeys.PLACE,
			HomeKeys.PLACE,
			CartKeys.PLACE,
			ProductKeys.PLACE,
			ReceiptKeys.PLACE);

	protected Subject subject;

	/** Whether the persistent token was tried already: once per run. */
	private boolean resumeTried;

	/** The session of the store's API every action of the presenters goes with. */
	protected final StoreSession session;

	protected CartManager cart;

	/**
	 * What the root view shows: the view of the first level, the unexpected-error alert and the dialog. The root
	 * presenter presents it; the application keeps it, so the alert and the dialogs reach the screen even while no
	 * navigation has been accepted, and a view layer can bind the root view before the first one.
	 */
	private final RootScope rootScope = new RootScope();

	/** The application's confirmations and alerts, drawn over the content: one per application. */
	private final Dialogs<Message> dialogs = new Dialogs<>(this, this.rootScope.dialog::set);

	/**
	 * What makes the runner of the application's actions: for its session, the address of its client, asked at each
	 * call ({@link #getClientAddress}), for what an action counts per address, and the client's language and time zone,
	 * asked at each call too ({@link #clientLocale}), for what an action shows.
	 */
	@FunctionalInterface
	public interface ActionsOf {

		ActionRunner of(ApiSession session, Supplier<String> clientAddress, Supplier<ClientLocale> locale);
	}

	/**
	 * @param actionsOf what makes the runner of the application's actions: in the server's process (a remote view, a
	 *                  desktop application), or over REST (the browser)
	 */
	protected StoreApplication(ActionsOf actionsOf) {
		super(PLACES);
		Objects.requireNonNull(actionsOf, "actionsOf");
		this.session = new StoreSession(api -> actionsOf.of(api, this::getClientAddress, this::clientLocale));
		this.session.onRenewed(this::userRenewed);
	}

	// :: Getters and Setters

	public RootPresenter getRootPresenter() {
		return (RootPresenter) this.presenterMap.get(RootKeys.PLACE.getId());
	}

	/** The scope of the page frame, which the root presenter presents. */
	public RootScope getRootScope() {
		return this.rootScope;
	}

	/** The application's confirmations and alerts, drawn over the content. */
	public Dialogs<Message> getDialogs() {
		return this.dialogs;
	}

	public StoreSession getSession() {
		return this.session;
	}

	/** What runs the presenters' actions, with the application's session. */
	public ActionRunner actions() {
		return this.session.actions();
	}

	/**
	 * The user a renewal of the session answered: the subject, when it is them, takes the roles they hold now, so a
	 * screen offers what the user may do now (the server checks again).
	 */
	protected void userRenewed(SessionUser user) {
		this.runAction(() -> {
			var current = this.subject;
			if (current != null && Objects.equals(current.getId(), user.id())) {
				current.setRoles(user.roles());
			}
		});
	}

	/**
	 * Releases every presenter, then ends the API session on the server: no one uses it after this application. The
	 * persistent sign-in stays, so the client that keeps its token comes back signed in.
	 */
	@Override
	public void release() {
		try {
			super.release();
		} finally {
			this.session.close();
		}
	}

	public Subject getSubject() {
		return this.subject;
	}

	public void setSubject(Subject subject) {
		this.subject = subject;
	}

	public CartManager getCart() {
		return this.cart;
	}

	public CartManager setCart(CartManager cart) {
		var old = this.cart;
		this.cart = cart;
		return old;
	}

	// :: Extentions

	public abstract String b64Cipher(String text);

	/**
	 * The address of the application's client, for what an action counts per address (the sign-in's limit): a remote
	 * view's socket's; {@code null} for an application with no client elsewhere, or one whose actions go over the
	 * network, where the server reads it.
	 */
	public abstract String getClientAddress();

	/**
	 * Shows an unexpected error: an action's failure by the text of its code ({@link ApiErrorMessages}), any other by
	 * its cause ({@code error.unexpectedWithCause}), translated by the view; {@code message}, the code's own
	 * description of what failed, goes to the log only. An action refused because the session ended signs out.
	 */
	@Override
	public void alertUnexpectedError(Log logger, String message, Throwable caught) {
		var log = logger != null ? logger : LOG;
		var failure = apiFailureOf(caught);
		if (failure != null && failure.is(Api.Error.SESSION_EXPIRED)) {
			// the session ended (its user changed, or it was signed out elsewhere): sign out, whatever was asked
			log.info("{}: the session ended", message);
			this.sessionLost();
			return;
		}
		this.rootScope.errorMessage.set(unexpectedError(caught));
		// The same message again is still a new error: the count tells the view to show it again
		this.rootScope.errorSeq.set(this.rootScope.errorSeq.get() + 1);
		log.error(message, caught);
	}

	// :: Session

	/**
	 * The user signed in, or a session was resumed: keeps who it is, and the persistent token, when there is one, for
	 * the next runs ({@link StorageKeys#AUTH_TOKEN}).
	 */
	public void startSession(SessionUser user, String persistentToken) {
		if (persistentToken != null) {
			this.clientPersistentStore()
					.secure()
					.set(StorageKeys.AUTH_TOKEN, persistentToken);
		}
		this.setSubject(Subject.of(user));
	}

	/**
	 * Signs in again with the persistent token of the last sign-in, if one is kept: the user skips the login. Once
	 * per run. A token the server no longer takes is forgotten; a server that cannot be reached keeps it, for the
	 * next run, and the application starts without a user.
	 */
	public void resumeSession() {
		if (this.resumeTried || this.subject != null) {
			return;
		}
		this.resumeTried = true;
		var token = this.clientPersistentStore()
				.secure()
				.get(StorageKeys.AUTH_TOKEN);
		if (StringUtils.isBlank(token)) {
			return;
		}
		SessionUser user;
		try {
			user = this.session.resume(token);
		} catch (RuntimeException caught) {
			LOG.warn("The session could not be resumed: {}", caught.toString());
			return;
		}
		if (user == null) {
			LOG.info("The persistent token is no longer good");
			this.clientPersistentStore()
					.secure()
					.remove(StorageKeys.AUTH_TOKEN);
			return;
		}
		this.startSession(user, null);
		LOG.info("Session resumed for user: {}", user.id());
	}

	/**
	 * Undoes a sign-in whose first screen could not open: the server ends the session and the persistent sign-in, and
	 * the user is forgotten here and between runs. The saved cart stays, for the same user to find after signing in.
	 */
	public void undoSignIn() {
		this.setSubject(null);
		if (this.session.isClosed()) {
			return; // the application ended: the session ended with it, and what the client keeps stays
		}
		this.forgetPersistentSignIn();
	}

	/**
	 * The user signs out: the server ends the session and the persistent sign-in, and nothing of it stays here, not
	 * even the saved cart.
	 */
	public void endSession() {
		this.setSubject(null);
		this.clientSessionStore()
				.remove(StorageKeys.CART);
		this.forgetPersistentSignIn();
	}

	/**
	 * The server would not take the session an action was refused with: the user is forgotten, with the persistent
	 * token, and goes to the login, which says why. The saved cart stays, under its user's id: the same user finds it
	 * after signing in again, and another user's Home leaves it out. Nothing happens without a user, or once the
	 * application ended.
	 */
	public void sessionLost() {
		if (this.subject == null || this.session.isClosed()) {
			return;
		}
		LOG.info("The session of user {} was lost", this.subject.getId());
		this.setSubject(null);
		this.forgetPersistentSignIn();
		new LoginKeys(this)
				.withSessionExpired(true)
				.flip();
	}

	/** Forgets the persistent token here, and ends the session with it on the server. */
	private void forgetPersistentSignIn() {
		this.clientPersistentStore()
				.secure()
				.remove(StorageKeys.AUTH_TOKEN);
		this.session.signOut();
	}

	/**
	 * What the user sees for an unexpected error, in their language: an action's failure by the text of its code
	 * ({@link ApiErrorMessages}), any other by its cause's message ({@code error.unexpectedWithCause}).
	 */
	public static Message unexpectedError(Throwable caught) {
		var failure = apiFailureOf(caught);
		if (failure != null) {
			return ApiErrorMessages.of(failure);
		}
		return StringUtils.isBlank(caught.getMessage())
				? Messages.errorUnexpected()
				: Messages.errorUnexpectedWithCause(caught.getMessage());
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

}
