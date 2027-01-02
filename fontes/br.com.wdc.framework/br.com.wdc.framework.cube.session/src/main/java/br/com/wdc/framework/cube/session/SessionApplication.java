package br.com.wdc.framework.cube.session;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.session.SessionStructs.SessionUser;
import br.com.wdc.framework.api.session.UserSession;
import br.com.wdc.framework.commons.concurrent.ProgressSink;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.CubePlace;

/**
 * A cube application with a signed-in user: the session of its API ({@link UserSession}), which every action of its
 * presenters goes with, the user it answers as ({@link #user()}), and the persistent sign-in, whose token the client
 * keeps in its secure persistent storage, under the key the application names.
 * <p>
 * The cycle: a sign-in starts the session ({@link #startSession}); the next run resumes it with the persistent token
 * ({@link #resumeSession}); a sign-in whose first screen could not open is undone ({@link #undoSignIn}); the user signs
 * out ({@link #endSession}); the server stops taking the session ({@link #sessionLost}). The application adds what is
 * its own in the hooks: {@link #sessionStarted}, {@link #sessionEnded}, {@link #userRenewed}. What the application keeps
 * of its user beyond the session's answer it reads with an action of its own, in {@link #sessionStarted}.
 */
public abstract class SessionApplication extends CubeApplication {

	private static final Log LOG = Log.getLogger(SessionApplication.class);

	/** How a session ended, for {@link #sessionEnded}. */
	public enum SessionEnd {

		/** A sign-in whose first screen could not open ({@link #undoSignIn}). */
		UNDONE,

		/** The user signed out ({@link #endSession}). */
		SIGNED_OUT,

		/** The server stopped taking the session ({@link #sessionLost}). */
		LOST
	}

	/**
	 * What makes the runner of the application's actions: for its session, the address of its client, asked at each
	 * call ({@link #getClientAddress}), for what an action counts per address, and the client's language and time zone,
	 * asked at each call too ({@link #clientLocale}), for what an action shows, and the application's clock
	 * ({@link #clock}), for the moment an action runs at when it runs in the process: the presentation and its actions
	 * agree on "now", a test's fixed clock included. A runner over REST leaves the clock to the server.
	 */
	@FunctionalInterface
	public interface ActionsOf {

		ActionRunner of(ApiSession session, Supplier<String> clientAddress, Supplier<ClientLocale> locale,
				Supplier<Clock> clock);
	}

	private final UserSession session;
	private final ActionRunner actions = new SessionActions();
	private final String tokenKey;
	private SessionUser user;

	/** Whether the persistent token was tried already: once per run. */
	private boolean resumeTried;

	/**
	 * @param places    the application's places, as in {@link CubeApplication#CubeApplication(List)}
	 * @param tokenKey  the key the persistent token is kept under, in the client's secure persistent storage
	 * @param actionsOf what makes the runner of the application's actions: in the server's process (a remote view, a
	 *                  desktop application), or over REST (the browser)
	 */
	protected SessionApplication(List<CubePlace> places, String tokenKey, ActionsOf actionsOf) {
		super(places);
		this.tokenKey = Objects.requireNonNull(tokenKey, "tokenKey");
		Objects.requireNonNull(actionsOf, "actionsOf");
		this.session = new UserSession(api -> actionsOf.of(api, this::getClientAddress, this::clientLocale, this::clock));
		this.session.onRenewed(this::renewed);
	}

	/** The session of the application's API. */
	public UserSession getSession() {
		return this.session;
	}

	/**
	 * What runs the presenters' actions, with the application's session. An action that needs a session, refused
	 * because the server no longer takes it ({@link Api.Error#SESSION_EXPIRED}), loses the session
	 * ({@link #sessionLost}, in a turn of the application's actions) before the refusal reaches the presenter: no
	 * presenter has to remember it, whether it shows the failure itself or leaves it to the application. A hook that
	 * fails meanwhile ({@link #sessionEnded}, {@link #userRenewed}) is told to {@link #alertUnexpectedError}: the caller
	 * is still answered what its action answered.
	 */
	public ActionRunner actions() {
		return this.actions;
	}

	/** The user signed in; {@code null} when there is none. */
	public SessionUser user() {
		return this.user;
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

	// :: Cycle

	/**
	 * The user signed in, or a session was resumed: keeps who it is, and the persistent token, when there is one, for
	 * the next runs; then {@link #sessionStarted}. Once the application ended, before or during the hook, no one is
	 * left to keep the persistent sign-in {@code persistentToken} made: nothing is kept, the application is told the
	 * sign-in was undone when the hook ran, and the persistent sign-in ends on the server. A resume makes none, and the
	 * client keeps the token it resumed with.
	 */
	public void startSession(SessionUser user, String persistentToken) {
		Objects.requireNonNull(user, "user");
		if (this.session.isClosed()) {
			this.session.endPersistentSignIn(persistentToken);
			return;
		}
		if (persistentToken != null) {
			this.clientPersistentStore()
					.secure()
					.set(this.tokenKey, persistentToken);
		}
		this.user = user;
		this.sessionStarted(user);
		if (this.session.isClosed()) {
			// released meanwhile, before the token was kept anywhere else: the persistent sign-in goes with it
			this.user = null;
			if (persistentToken != null) {
				this.clientPersistentStore()
						.secure()
						.remove(this.tokenKey);
			}
			this.sessionEnded(SessionEnd.UNDONE);
			this.session.endPersistentSignIn(persistentToken);
		}
	}

	/**
	 * Signs in again with the persistent token of the last sign-in, if one is kept: the user skips the login. Once per
	 * run, and only without a user. A token the server no longer takes is forgotten; a server that cannot be reached
	 * keeps it, for the next run, and the application starts without a user.
	 */
	public void resumeSession() {
		if (this.resumeTried || this.user != null) {
			return;
		}
		this.resumeTried = true;
		var token = this.clientPersistentStore()
				.secure()
				.get(this.tokenKey);
		if (token == null || token.isBlank()) {
			return;
		}
		SessionUser resumed;
		try {
			resumed = this.session.resume(token);
		} catch (RuntimeException caught) {
			LOG.warn("The session could not be resumed: {}", caught.toString());
			return;
		}
		if (resumed == null) {
			LOG.info("The persistent token is no longer good");
			this.clientPersistentStore()
					.secure()
					.remove(this.tokenKey);
			return;
		}
		this.startSession(resumed, null);
		LOG.info("Session resumed for user: {}", resumed.id());
	}

	/**
	 * Undoes a sign-in whose first screen could not open: the user is forgotten, then {@link #sessionEnded}, then the
	 * server ends the session and the persistent sign-in, and the client forgets its token. Once the application ended,
	 * the session ended with it: the user is only forgotten, the application is told nothing (it has no presenters left
	 * to hear it), and what the client keeps stays.
	 */
	public void undoSignIn() {
		this.user = null;
		if (this.session.isClosed()) {
			return;
		}
		this.sessionEnded(SessionEnd.UNDONE);
		this.forgetPersistentSignIn();
	}

	/**
	 * The user signs out: the user is forgotten, then {@link #sessionEnded}, then the server ends the session and the
	 * persistent sign-in, and the client forgets its token.
	 */
	public void endSession() {
		this.user = null;
		this.sessionEnded(SessionEnd.SIGNED_OUT);
		this.forgetPersistentSignIn();
	}

	/**
	 * The server would not take the session an action was refused with: the user is forgotten, with the persistent
	 * token, then {@link #sessionEnded} (where the application goes to its login, saying why). Nothing happens without
	 * a user, or once the application ended.
	 */
	public void sessionLost() {
		if (this.user == null || this.session.isClosed()) {
			return;
		}
		LOG.info("The session of user {} was lost", this.user.id());
		this.user = null;
		this.forgetPersistentSignIn();
		this.sessionEnded(SessionEnd.LOST);
	}

	/**
	 * Whether {@code caught} is the refusal of an ended session ({@link Api.Error#SESSION_EXPIRED}): if so, the session
	 * is lost ({@link #sessionLost}). For {@link #alertUnexpectedError}, which then shows nothing else.
	 */
	protected boolean endedTheSession(Throwable caught) {
		for (var cause = caught; cause != null; cause = cause.getCause()) {
			if (cause instanceof ApiException failure) {
				if (failure.is(Api.Error.SESSION_EXPIRED)) {
					this.sessionLost();
					return true;
				}
				return false;
			}
		}
		return false;
	}

	// :: Hooks

	/** The session started or was resumed, for {@code user}. Nothing unless overridden. */
	protected void sessionStarted(SessionUser user) {
		// nothing
	}

	/** The session ended, as {@code how} says; {@link #user()} is already {@code null}. Nothing unless overridden. */
	protected void sessionEnded(SessionEnd how) {
		// nothing
	}

	/**
	 * A renewal of the session answered {@code user}, the one signed in, with the roles they hold now: in a turn of
	 * the application's actions, after {@link #user()} took it. Nothing unless overridden.
	 */
	protected void userRenewed(SessionUser user) {
		// nothing
	}

	// :: Internals

	private void renewed(SessionUser renewed) {
		this.runAction(() -> {
			var current = this.user;
			if (current != null && Objects.equals(current.id(), renewed.id())) {
				this.user = renewed;
				this.tellingFailure("After the session was renewed", () -> this.userRenewed(renewed));
			}
		});
	}

	/** Runs a hook in the middle of an action of someone else, whose answer its failure must not replace. */
	private void tellingFailure(String when, Runnable hook) {
		try {
			hook.run();
		} catch (RuntimeException failed) {
			this.alertUnexpectedError(LOG, when, failed);
		}
	}

	/** The session's runner, through which every action of the presenters goes: it sees a session the server lost. */
	private final class SessionActions implements ActionRunner {

		@Override
		public <O> O run(ApiAction<O> action) {
			try {
				return SessionApplication.this.session.actions()
						.run(action);
			} catch (ApiException refused) {
				throw this.refused(action, refused);
			}
		}

		@Override
		public <O, P> O run(ApiAction.Reporting<O, P> action, ProgressSink<? super P> progress) {
			try {
				return SessionApplication.this.session.actions()
						.run(action, progress);
			} catch (ApiException refused) {
				throw this.refused(action, refused);
			}
		}

		private ApiException refused(ApiAction<?> action, ApiException refused) {
			if (refused.is(Api.Error.SESSION_EXPIRED) && !action.contract()
					.isPublic()) {
				var app = SessionApplication.this;
				app.runAction(() -> app.tellingFailure("After the session was lost", app::sessionLost));
			}
			return refused;
		}
	}

	/** Forgets the persistent token here, and ends the session with it on the server. */
	private void forgetPersistentSignIn() {
		this.clientPersistentStore()
				.secure()
				.remove(this.tokenKey);
		this.session.signOut();
	}
}
