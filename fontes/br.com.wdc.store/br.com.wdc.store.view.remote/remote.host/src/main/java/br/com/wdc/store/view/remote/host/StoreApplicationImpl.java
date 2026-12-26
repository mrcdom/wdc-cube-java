package br.com.wdc.store.view.remote.host;

import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteApplication;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import br.com.wdc.framework.cube.remote.RemoteApplicationSupport;
import br.com.wdc.framework.cube.remote.RemoteHosting;
import br.com.wdc.store.api.impl.StoreApiImpls;
import br.com.wdc.store.presentation.StoreApplication;

/**
 * The store served to remote views: a {@link StoreApplication} whose client is a remote view
 * ({@link RemoteApplicationSupport}, installed as its host). What every remote application shares is the framework's
 * ({@link RemoteHosting}); what is here is the store's own.
 */
public class StoreApplicationImpl extends StoreApplication implements RemoteApplication {

	private static volatile RemoteHosting<StoreApplicationImpl> hosting;
	private static volatile ActionsOf actionsOf = StoreApiImpls::actions;

	/**
	 * Makes the hosting of the remote views, signed and ciphered with {@code security}. Called once during bootstrap.
	 * The remote views run the store's actions in this process ({@link StoreApiImpls#actions}), counting their
	 * client's address.
	 */
	public static RemoteHosting<StoreApplicationImpl> initialize(RemoteAppSecurity security) {
		return initialize(security, StoreApiImpls::actions);
	}

	/** {@link #initialize(RemoteAppSecurity)}, with what runs the actions of each remote view's session. */
	public static RemoteHosting<StoreApplicationImpl> initialize(RemoteAppSecurity security, ActionsOf actions) {
		actionsOf = actions;
		hosting = new RemoteHosting<>(security, StoreApplicationImpl::new);
		return hosting;
	}

	/** The hosting, once {@link #initialize} ran; {@code null} before. */
	public static RemoteHosting<StoreApplicationImpl> hosting() {
		return hosting;
	}

	/** The remote view sessions, once {@link #initialize} ran; {@code null} before. */
	public static RemoteApplicationRegistry<StoreApplicationImpl> getRegistry() {
		var current = hosting;
		return current == null ? null : current.registry();
	}

	private final RemoteApplicationSupport support;

	/** A remote view's presenters run the store's actions as {@link #initialize} was told. */
	public StoreApplicationImpl(String id) {
		super(actionsOf);
		this.support = hosting.attach(this, id);
		this.useHost(this.support.clientHost());
	}

	@Override
	public RemoteApplicationSupport getRemote() {
		return this.support;
	}

	/** A signed-in user's session waits for its client to reconnect, until it expires. */
	@Override
	public boolean keepsSessionWithoutConnection() {
		return this.getSubject() != null;
	}

	@Override
	public String b64Cipher(String text) {
		return this.getDataSecurity()
				.b64Cipher(text);
	}

	/** Once, whatever comes to it first: the presenters, the session with them, then the registry. */
	@Override
	public void release() {
		hosting.release(this, super::release);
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
				this.getRootPresenter()
						.signOutIfChanged();
			}
		});
	}

	/** Notices may have been missed: the user here is checked against what they signed in as. */
	public void signOutUserIfChanged() {
		this.support.runAsAction(() -> {
			if (this.getSubject() != null) {
				this.getRootPresenter()
						.signOutIfChanged();
			}
		});
	}
}
