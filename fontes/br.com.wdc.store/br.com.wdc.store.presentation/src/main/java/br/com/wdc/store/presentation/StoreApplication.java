package br.com.wdc.store.presentation;

import java.util.List;
import java.util.Objects;

import org.apache.commons.lang3.StringUtils;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.session.SessionStructs.SessionUser;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.cube.CubePlace;
import br.com.wdc.framework.cube.Dialogs;
import br.com.wdc.framework.cube.session.SessionApplication;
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
import br.com.wdc.store.presentation.presenter.restricted.home.HomePresenter;
import br.com.wdc.store.presentation.presenter.restricted.products.ProductKeys;
import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptKeys;
import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptPresenter;

public abstract class StoreApplication extends SessionApplication {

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

	/** Who is signed in, as the screens greet them: made from the session's user ({@link #sessionStarted}). */
	protected Subject subject;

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
	 * @param actionsOf what makes the runner of the application's actions: in the server's process (a remote view, a
	 *                  desktop application), or over REST (the browser)
	 */
	protected StoreApplication(ActionsOf actionsOf) {
		super(PLACES, StorageKeys.AUTH_TOKEN, actionsOf);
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

	/**
	 * The user a renewal of the session answered: the subject, when it is them, takes the roles they hold now, so a
	 * screen offers what the user may do now (the server checks again).
	 */
	@Override
	protected void userRenewed(SessionUser user) {
		var current = this.subject;
		if (current != null && Objects.equals(current.getId(), user.id())) {
			current.setRoles(user.roles());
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
	 * Shows an unexpected error: an action's failure by the text of its code ({@link ApiErrorMessages}), any other by
	 * its cause ({@code error.unexpectedWithCause}), translated by the view; {@code message}, the code's own
	 * description of what failed, goes to the log only. An action refused because the session ended signs out.
	 */
	@Override
	public void alertUnexpectedError(Log logger, String message, Throwable caught) {
		var log = logger != null ? logger : LOG;
		if (this.endedTheSession(caught)) {
			// the session ended (its user changed, or it was signed out elsewhere): signed out, whatever was asked
			log.info("{}: the session ended", message);
			return;
		}
		this.rootScope.errorMessage.set(unexpectedError(caught));
		// The same message again is still a new error: the count tells the view to show it again
		this.rootScope.errorSeq.set(this.rootScope.errorSeq.get() + 1);
		log.error(message, caught);
	}

	/**
	 * The client told another time zone (a remote page tells its own after the Home may have loaded): the days the
	 * screens show are made in it, so the purchases and the receipt on screen are read again.
	 */
	@Override
	protected void clientLocaleChanged(ClientLocale previous) {
		if (Objects.equals(previous.timeZone(), this.clientLocale()
				.timeZone())) {
			return;
		}
		for (var presenter : List.copyOf(this.presenterMap.values())) {
			if (presenter instanceof HomePresenter home) {
				home.timeZoneChanged();
			} else if (presenter instanceof ReceiptPresenter receipt) {
				receipt.timeZoneChanged();
			}
		}
	}

	// :: Session

	/** The user signed in, or a session was resumed: the screens greet them. */
	@Override
	protected void sessionStarted(SessionUser user) {
		this.setSubject(Subject.of(user));
	}

	/**
	 * The session ended. Undone, or lost: the saved cart stays, under its user's id, for the same user to find after
	 * signing in again (another user's Home leaves it out). Signed out: nothing of it stays here, not even the saved
	 * cart. Lost: the user goes to the login, which says why.
	 */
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
