package br.com.wdc.store.view.remote.host;

import java.util.Map;

import org.apache.commons.lang3.exception.ExceptionUtils;

import br.com.wdc.framework.commons.function.ThrowingSupplier;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.storage.ClientStorage;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.cube.ChosenFile;
import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.remote.RemoteApplication;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import br.com.wdc.framework.cube.remote.RemoteApplicationSupport;
import br.com.wdc.store.api.impl.StoreApiImpls;
import br.com.wdc.store.presentation.StoreApplication;

/**
 * Store-specific remote application implementation.
 * <p>
 * Extends {@link StoreApplication} (keeping presenter compatibility) and implements {@link RemoteApplication} by delegating to
 * {@link RemoteApplicationSupport}.
 */
public class StoreApplicationImpl extends StoreApplication implements RemoteApplication {

	private static final Log LOG = Log.getLogger(StoreApplicationImpl.class);

	private static RemoteApplicationRegistry<StoreApplicationImpl> registry;
	private static volatile ActionsOf actionsOf = StoreApiImpls::actions;

	/**
	 * Initializes module-level references. Called once during bootstrap. The remote views run the store's actions in
	 * this process ({@link StoreApiImpls#actions}), counting their client's address.
	 */
	public static void initialize(RemoteApplicationRegistry<StoreApplicationImpl> reg) {
		initialize(reg, StoreApiImpls::actions);
	}

	/**
	 * Initializes module-level references, with what runs the actions of each remote view's session. Called once during
	 * bootstrap.
	 */
	public static void initialize(RemoteApplicationRegistry<StoreApplicationImpl> reg, ActionsOf actions) {
		registry = reg;
		actionsOf = actions;
	}

	public static RemoteApplicationRegistry<StoreApplicationImpl> getRegistry() {
		return registry;
	}

	// :: Instance fields

	private final RemoteApplicationSupport support;
	private final Defer cleanUp = new Defer();

	// :: Constructor

	/** A remote view's presenters run the store's actions as {@link #initialize} was told. */
	public StoreApplicationImpl(String id) {
		super(actionsOf);
		this.support = new RemoteApplicationSupport(id, new HostCallbacks(), registry.getSecurity());
		this.support.postConstruct(this);
	}

	// :: Deliveries

	/** A load off the turn of the actions runs on a virtual thread. */
	@Override
	protected void startOffTurn(Runnable call) {
		Thread.ofVirtual().name("store-delivery").start(call);
	}

	/** Every load answered: the client, told more was coming, is told nothing is. */
	/** A file the user chose is read from the client, over the connection. */
	@Override
	protected ThrowingSupplier<byte[]> requestClientFile(ChosenFile file, long limit, boolean head) {
		return this.support.requestClientFile(file, limit, head);
	}

	@Override
	protected void deliveriesSettled() {
		this.support.deliveriesSettled();
	}

	// :: StoreApplication overrides

	/** A signed-in user's session waits for its client to reconnect, until it expires. */
	@Override
	public boolean keepsSessionWithoutConnection() {
		return this.getSubject() != null;
	}

	@Override
	public String b64Cipher(String text) {
		return this.support.getDataSecurity().b64Cipher(text);
	}

	@Override
	public String decipherClientValue(String b64Text) {
		return this.support.getDataSecurity().b64Decipher(b64Text);
	}

	/** The socket's client, or the last one's after it closed ({@link RemoteApplicationSupport#getClientAddress}). */
	@Override
	public String getClientAddress() {
		return this.support.getClientAddress();
	}

	@Override
	public ClientStorage clientSessionStore() {
		return this.support.getClientStorage().session();
	}

	@Override
	public ClientStorage clientPersistentStore() {
		return this.support.getClientStorage().persistent();
	}

	@Override
	public void updateHistory() {
		this.support.updateHistory();
	}

	// :: Lifecycle

	@Override
	public void release() {
		if (!this.support.release()) {
			return; // released already: a close, the expiry and a client gone elsewhere may each come to it
		}
		try {
			this.cleanUp.run();
			super.release();
		} catch (Exception caught) {
			LOG.error("Running removeInstanceAction", caught);
		} finally {
			registry.remove(this.getId(), this);
		}
	}

	// :: The user changed

	/**
	 * The sessions of {@code userId} were ended: if that is the user here, and they are no longer what they signed in
	 * as, the user is forgotten and the page goes to the login, saying their account changed. As an action of this
	 * application, after the one in progress — a sign-in that started before the change is checked once it ends. The
	 * notice names a user, not a moment, and may arrive late: a page signed in after the change stays signed in.
	 */
	public void signOutUser(long userId) {
		this.support.runAsAction(() -> {
			var subject = this.getSubject();
			if (subject != null && subject.getId() != null && subject.getId() == userId) {
				this.getRootPresenter().signOutIfChanged();
			}
		});
	}

	/** Notices may have been missed: the user here is checked against what they signed in as. */
	public void signOutUserIfChanged() {
		this.support.runAsAction(() -> {
			if (this.getSubject() != null) {
				this.getRootPresenter().signOutIfChanged();
			}
		});
	}

	// :: RemoteApplication interface

	@Override
	public RemoteApplicationSupport getRemote() {
		return this.support;
	}

	// :: Factory (used by RemoteApplicationRegistry)

	@SuppressWarnings("unchecked")
	public static StoreApplicationImpl createApp(String appId, Map<String, Object> request) {
		var app = new StoreApplicationImpl(appId);
		try {
			app.cleanUp.push(() -> registry.remove(appId, app));
			app.support.setLifeSpan(registry.getSessionLifeSpan());

			// with the connection's key, what the client keeps and the address it is at
			app.support.start(request);
		} catch (Exception caught) {
			app.release();
			return ExceptionUtils.rethrow(caught);
		}
		return app;
	}

	// :: Host callbacks

	private class HostCallbacks implements RemoteApplicationSupport.Host {

		@Override
		public CubeApplication getCubeApp() {
			return StoreApplicationImpl.this;
		}

		@Override
		public RemoteApplicationRegistry<?> getRegistry() {
			return registry;
		}

		@Override
		public void performGo(CubeIntent intent) {
			StoreApplicationImpl.this.flip(intent);
		}

		@Override
		public boolean isAuthenticated() {
			return StoreApplicationImpl.this.getSubject() != null;
		}
	}
}
