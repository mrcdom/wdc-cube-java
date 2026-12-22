package br.com.wdc.framework.cube;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import br.com.wdc.framework.commons.function.ThrowingSupplier;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.storage.ClientStorage;

public abstract class CubeApplication {
    
    private static final Log LOG = Log.getLogger(CubeApplication.class.getSimpleName());

	/** The presenters alive, by place id: replaced whole when a navigation is accepted, never changed in place. */
	protected volatile Map<Integer, CubePresenter> presenterMap;

	protected Map<String, Object> attributeMap;

	protected CubePlace lastPlace;

	protected String fragment;

	/**
	 * The turn of the actions of this application ({@link #runExclusively}). A monitor and its {@code wait}, not a
	 * {@code java.util.concurrent} lock, because the same presenters run in the browser under TeaVM, whose threads
	 * support monitors and nothing else.
	 */
	private final Object actionMonitor = new Object();

	/** The thread of the action in progress, and how deep it is in actions that run others; {@code null} when none runs. */
	private Thread actionThread;
	private int actionDepth;

	/** The turns, given in the order actions arrive: the next one to give, and the one that may run now. */
	private long nextTurn;
	private long turnNow;

	protected CubeApplication() {
		this.presenterMap = this.createPresenterMap();
		this.attributeMap = this.createAttributeMap();
	}

	public void release() {
		var presenterIds = new ArrayList<Integer>();
		presenterIds.addAll(presenterMap.keySet());

		presenterIds.sort(Comparator.reverseOrder());

		for (var presenterId : presenterIds) {
			var presenter = presenterMap.remove(presenterId);
			if (presenter != null) {
				if (presenter instanceof AbstractPresenter<?, ?> released) {
					released.markReleased();
				}
				try {
					presenter.release();
				} catch (Exception caught) {
				    LOG.error("releasing " + presenter.getClass() + ": " + caught.getMessage());
				}
			}
		}

		this.presenterMap.clear();
	}

	/**
	 * Runs the body of an action, one at a time per application: an action that starts while another one runs (two
	 * clicks on "Buy" while the first waits on the network) waits for it. No action sees another one's state halfway,
	 * and a double click makes two purchases one after the other, never interleaved. The actions that wait run in the
	 * order they arrived: a click and then Back run in that order. An action that runs another one, on the same thread,
	 * runs it at once.
	 */
	public final void runExclusively(Runnable body) {
		synchronized (this.actionMonitor) {
			var current = Thread.currentThread();
			if (this.actionThread == current) {
				this.actionDepth++;
			} else {
				this.waitTurn(current, 1);
			}
		}
		try {
			body.run();
		} finally {
			synchronized (this.actionMonitor) {
				if (--this.actionDepth == 0) {
					this.giveTurn();
				}
			}
		}
	}

	/**
	 * Waits, inside an action, for an answer another action gives — the click on an "Are you sure?" dialog — and returns
	 * it. Meanwhile the action lets the others run: the click that answers, Back, a push. Once the answer is given, the
	 * action waits for its turn again, behind the ones that arrived before, and goes on. What it read before waiting may
	 * have changed by then: the page it asked from may be gone (its presenter released, which should give the answer
	 * that cancels).
	 *
	 * <p>
	 * Not inside a navigation: a navigation is one step, and the actions that ran while it waited would change what it is
	 * composing.
	 * </p>
	 *
	 * @throws IllegalStateException outside an action of this application, or inside a navigation
	 */
	public final <T> T await(Answer<T> answer) {
		synchronized (this.actionMonitor) {
			var current = Thread.currentThread();
			if (this.actionThread != current) {
				throw new IllegalStateException("await is for the thread of an action of this application");
			}
			if (this.navigation != null) {
				throw new IllegalStateException("An action cannot wait for an answer inside a navigation");
			}
			answer.whenDone(() -> {
				synchronized (this.actionMonitor) {
					this.actionMonitor.notifyAll();
				}
			});
			var depth = this.actionDepth;
			this.giveTurn();
			var interrupted = false;
			while (!answer.isDone()) {
				try {
					this.actionMonitor.wait();
				} catch (InterruptedException e) {
					interrupted = true;
				}
			}
			this.waitTurn(current, depth);
			if (interrupted) {
				current.interrupt();
			}
		}
		return answer.value();
	}

	// :: Calls off the turn of the actions (Delivery)

	/** How many calls of one application run at once; the others wait, off the turn, for one to end. */
	public static final int MAX_DELIVERIES_RUNNING = 4;

	/** Guards the counts of the deliveries; a monitor, as the turn's, for TeaVM. */
	private final Object deliveryMonitor = new Object();

	private final List<Runnable> navigationAccepted = new ArrayList<>();
	private int deliveriesPending;
	private int deliveriesRunning;

	/**
	 * How many calls started off the turn ({@link Delivery}) have not had their answer applied yet, the
	 * {@link Delivery#complementary() complementary} ones left out: a remote host tells its client that more is coming
	 * while there are any.
	 */
	public final int deliveriesPending() {
		synchronized (this.deliveryMonitor) {
			return this.deliveriesPending;
		}
	}

	/** What a delivery does with its outcome, in a turn of the actions: the value, or the failure. */
	interface DeliveryAnswer<T> {

		void accept(T value, Exception failure);
	}

	/**
	 * Runs {@code call} off the turn ({@link #startOffTurn}), at most {@link #MAX_DELIVERIES_RUNNING} at a time, then
	 * hands its outcome to {@code answer} in a turn of the actions, in the host's context ({@link #dispatch}). A
	 * {@code counted} call is among the {@link #deliveriesPending pending} until then.
	 */
	final <T> void deliver(ThrowingSupplier<T> call, DeliveryAnswer<T> answer, boolean counted) {
		if (counted) {
			synchronized (this.deliveryMonitor) {
				this.deliveriesPending++;
			}
		}
		var settled = new AtomicBoolean(!counted);
		Runnable settle = () -> {
			if (settled.compareAndSet(false, true)) {
				this.deliverySettled();
			}
		};
		try {
			this.startOffTurn(() -> this.runDelivery(call, answer, settle));
		} catch (RuntimeException | Error e) {
			settle.run();
			throw e;
		}
	}

	private <T> void runDelivery(ThrowingSupplier<T> call, DeliveryAnswer<T> answer, Runnable settle) {
		try {
			T value = null;
			Exception failure = null;
			try {
				this.takeDeliverySlot();
				try {
					value = call.getThrows();
				} finally {
					this.giveDeliverySlot();
				}
			} catch (Exception caught) {
				failure = caught;
			}
			final T outcome = value;
			final Exception outcomeFailure = failure;
			this.dispatch(() -> {
				try {
					this.runExclusively(() -> answer.accept(outcome, outcomeFailure));
				} finally {
					settle.run();
				}
			});
		} catch (RuntimeException | Error e) {
			settle.run();
			throw e;
		}
	}

	private void takeDeliverySlot() throws InterruptedException {
		synchronized (this.deliveryMonitor) {
			while (this.deliveriesRunning >= MAX_DELIVERIES_RUNNING) {
				this.deliveryMonitor.wait();
			}
			this.deliveriesRunning++;
		}
	}

	private void giveDeliverySlot() {
		synchronized (this.deliveryMonitor) {
			this.deliveriesRunning--;
			this.deliveryMonitor.notifyAll();
		}
	}

	private void deliverySettled() {
		boolean none;
		synchronized (this.deliveryMonitor) {
			none = --this.deliveriesPending == 0;
		}
		if (none) {
			this.deliveriesSettled();
		}
	}

	/**
	 * Starts a delivery's call off the turn of the actions. A thread of its own; a host on a JVM gives it a virtual
	 * thread, a test may run it at once.
	 */
	protected void startOffTurn(Runnable call) {
		new Thread(call, "cube-delivery").start();
	}

	/**
	 * Runs a delivery's answer where this application changes its screen: at once by default; a host whose views belong
	 * to a UI thread or a UI lock (SWT, Vaadin) hands it there. The answer then waits for its turn of the actions.
	 */
	protected void dispatch(Runnable answer) {
		answer.run();
	}

	/** Every delivery started has had its answer applied: a remote host tells its client nothing more is coming. */
	protected void deliveriesSettled() {
		// NOOP
	}

	/**
	 * Deciphers a value a remote client ciphered with the key of its connection ({@link FormParam#ciphered}). Only an
	 * application with remote clients has such a key.
	 *
	 * @throws UnsupportedOperationException in an application with no remote client
	 */
	public String decipherClientValue(String b64Text) {
		throw new UnsupportedOperationException(getClass().getSimpleName() + " has no remote client");
	}

	/** Takes a turn and waits for it; holding the monitor. */
	private void waitTurn(Thread current, int depth) {
		var turn = this.nextTurn++;
		var interrupted = false;
		while (this.actionThread != null || turn != this.turnNow) {
			try {
				this.actionMonitor.wait();
			} catch (InterruptedException e) {
				interrupted = true;
			}
		}
		this.actionThread = current;
		this.actionDepth = depth;
		if (interrupted) {
			current.interrupt();
		}
	}

	/** The action in progress lets go: the next turn may run; holding the monitor. */
	private void giveTurn() {
		this.actionThread = null;
		this.actionDepth = 0;
		this.turnNow++;
		this.actionMonitor.notifyAll();
	}

	/** Runs {@code listener} each time a navigation is accepted, before what waited for its commit ({@link Dialogs}). */
	final void whenNavigationAccepted(Runnable listener) {
		this.navigationAccepted.add(listener);
	}

	/**
	 * A navigation was accepted: tells the listeners, in the order they came, each one whatever failed before it.
	 * Returns the first failure, the others suppressed in it; {@code null} when none failed.
	 */
	final Throwable navigationAccepted() {
		Throwable failure = null;
		for (var listener : List.copyOf(this.navigationAccepted)) {
			try {
				listener.run();
			} catch (Throwable listenerFailed) {
				failure = CubeNavigation.joined(failure, listenerFailed);
			}
		}
		return failure;
	}

	/**
	 * Runs {@code effect} once the navigation in progress is accepted, after its composition took the place of the old
	 * one; at once when no navigation runs. A navigation that fails never runs it, so what the journal brings back finds
	 * everything outside the props as it was. For what a navigation starts or stops outside the props: a timer, a
	 * subscription, a load whose answer comes later.
	 *
	 * <p>
	 * The effects run in the order they were asked for, after the history, while the accepted navigation still holds
	 * the slot: what they change in the props is not journaled, an effect an effect asks for runs at once, and a
	 * navigation they ask for runs once every effect ran and the slot was given back. A failure of one does not stop the
	 * others; the first reaches the caller of the navigation, with the composition kept and the other failures
	 * suppressed in it.
	 * </p>
	 */
	public final void afterCommit(Runnable effect) {
		var running = this.navigation;
		if (running == null || !running.addEffect(effect)) {
			effect.run();
		}
	}

	public CubePlace getLastPlace() {
		return this.lastPlace;
	}

	public String getFragment() {
		return this.fragment;
	}

	public void setFragment(String fragment) {
		this.fragment = fragment;
	}

	public void publishParameters(CubeIntent intent) {
		for (var presenter : this.presenterMap.values()) {
			presenter.publishParameters(intent);
		}
	}

	public void commitComputedState() {
		for (var presenter : this.presenterMap.values()) {
			try {
				presenter.commitComputedState();
			} catch (Exception caught) {
			    LOG.error("Processing " + presenter.getClass().getSimpleName() + ": " + caught.getMessage());
			}
		}
	}

	public CubeIntent newIntent() {
		var place = new CubeIntent();
		place.setPlace(this.lastPlace);
		this.publishParameters(place);
		return place;
	}

	/** The navigation that holds the slot; {@code null} when none runs. */
	volatile CubeNavigation<?> navigation;

	/** Guards the slot, and wakes whoever waits for it ({@link #navigate}). */
	private final Object navigationMonitor = new Object();

	/** The last navigation asked from another thread that waits for the slot: an earlier one gives up. */
	private Object waitingNavigation;

	/** How many navigations ended, and whether the last one was accepted. */
	private long navigationsEnded;
	private boolean lastNavigationAccepted;

	/** A navigation asked while an accepted one finishes, on its thread: it runs once that one gave the slot back. */
	private Runnable deferredNavigation;

	/** Checks, in tests, that each navigation could be undone ({@link UndoProbe}); {@code null} otherwise. */
	NavigationProbe probe;

	/** What a navigation calls before it starts, when a probe is installed. */
	interface NavigationProbe {

		void beforeNavigation(CubeApplication app, CubePlace target, CubeIntent intent);
	}

	/**
	 * Goes to the place, walking its path from the root. {@code false} when some presenter interrupted the walk. When it
	 * fails, the composition from before comes back as it was before the failure is thrown (see {@link CubeNavigation}).
	 *
	 * <p>
	 * While another navigation holds the slot:
	 * </p>
	 * <ul>
	 * <li>asked on its thread before its composition was accepted (a presenter in {@code applyParameters}), it is a
	 * redirect: it interrupts that one and takes over what it made;</li>
	 * <li>asked on its thread once its composition was accepted (a listener, the history, an effect), it runs as soon as
	 * that one gives the slot back, and returns {@code true} meanwhile; the last one asked is the one that runs;</li>
	 * <li>asked on another thread, it waits for the slot. Only the last one that waits goes on: an earlier one gives up
	 * ({@code false}), and so does the one that waits when the navigation it waited for fails.</li>
	 * </ul>
	 */
	public boolean navigate(CubePlace target, CubeIntent intent) {
		var current = this.navigation;
		if (current != null && current.thread == Thread.currentThread() && current.isCommitted()) {
			this.deferredNavigation = () -> this.navigate(target, intent);
			return true;
		}
		var probe = this.probe;
		if (probe != null && current == null) {
			probe.beforeNavigation(this, target, intent);
		}
		var navigation = this.newNavigation();
		return navigation != null && navigation.execute(target, intent);
	}

	/** Goes to the place named in the address ({@code name?param=value}). */
	public boolean go(String address) {
		return this.go(CubeIntent.parse(address));
	}

	/** Goes to the intent's place, resolving it by name in the place tree; an unknown name goes to the root. */
	public boolean go(CubeIntent intent) {
		var place = this.resolvePlace(intent.getPlace());
		intent.setPlace(place);
		return this.navigate(place, intent);
	}

	/**
	 * The place of this application's tree with the same name; the root when there is none. A place of this tree is
	 * itself; one of another tree is found by its name, like an unresolved one.
	 */
	public CubePlace resolvePlace(CubePlace place) {
		var root = this.getRootPlace();
		if (place == null) {
			return root;
		}
		if (!place.isUnresolved() && place.getPath()
				.get(0) == root) {
			return place;
		}
		var found = root.find(place.getName());
		return found != null ? found : root;
	}

	/**
	 * Takes the slot for a new navigation: at once when it is free; as a redirect of the one that holds it, on its
	 * thread; after waiting for it, on another thread ({@link #navigate}). {@code null} when it gave up.
	 */
	CubeNavigation<?> newNavigation() {
		var me = Thread.currentThread();
		synchronized (this.navigationMonitor) {
			Object waiting = null;
			while (this.navigation != null && this.navigation.thread != me) {
				if (waiting == null) {
					waiting = new Object();
					this.waitingNavigation = waiting;
				}
				var ended = this.navigationsEnded;
				try {
					while (this.navigationsEnded == ended) {
						this.navigationMonitor.wait();
					}
				} catch (InterruptedException e) {
					me.interrupt();
					if (this.waitingNavigation == waiting) {
						this.waitingNavigation = null;
					}
					return null;
				}
				if (this.waitingNavigation != waiting) {
					return null; // a later request took its place
				}
				if (!this.lastNavigationAccepted) {
					this.waitingNavigation = null;
					return null; // the navigation it waited for failed
				}
			}
			if (waiting != null) {
				this.waitingNavigation = null;
			}

			var current = this.navigation;
			var newContext = new CubeNavigation<>(this);
			if (current != null) {
				// checked before interrupting: the navigation in progress then rolls back and gives its slot back
				if (current.reflowCount > 10) {
					throw new IllegalStateException("Navigation recursion detected");
				}

				current.interrupt();

				newContext.reflowCount = current.reflowCount + 1;

				// Migrate created presenters from interrupted navigation
				newContext.newPresenterMap.putAll(current.newPresenterMap);
				// and its journal: a failure goes back to the composition from before the first navigation
				newContext.journal = current.journal;
				// and what waits for the commit
				newContext.effects = current.effects;
				// and, for a probe, that it must not commit
				newContext.trial = current.trial;
			}
			this.navigation = newContext;
			return newContext;
		}
	}

	/**
	 * {@code ended} gives the slot back, if it still holds it (a navigation it redirected may have taken it), and wakes
	 * whoever waits for it; then runs the navigation asked while it finished. Returns how that one failed, or
	 * {@code null}.
	 */
	final Throwable endNavigation(CubeNavigation<?> ended, boolean accepted) {
		synchronized (this.navigationMonitor) {
			if (this.navigation == ended) {
				this.navigation = null;
			}
			// a probe's trial is no end: what waits for the slot waits for the navigation that follows it
			if (!ended.trial || accepted) {
				this.navigationsEnded++;
				this.lastNavigationAccepted = accepted;
				this.navigationMonitor.notifyAll();
			}
		}
		var deferred = this.deferredNavigation;
		this.deferredNavigation = null;
		if (deferred != null && accepted) {
			try {
				deferred.run();
			} catch (Throwable failed) {
				return failed;
			}
		}
		return null;
	}

	// Abstract

	public abstract CubePlace getRootPlace();

	public abstract void updateHistory();

	/** Session storage — in-memory, lives while the app instance is active. */
	public abstract ClientStorage clientSessionStore();

	/** Persistent storage — survives restarts; call {@code .secure()} for secure backing. */
	public abstract ClientStorage clientPersistentStore();
	
	protected abstract Map<Integer, CubePresenter> createPresenterMap();

	/**
	 * Factory for the attribute map. Override to return a thread-safe map
	 * in multi-threaded environments (e.g. ConcurrentHashMap).
	 */
	protected Map<String, Object> createAttributeMap() {
		return new java.util.HashMap<>();
	}

	/** A failure nobody handled, such as one caught by a guarded action. Logs it; the application may also show it. */
	public void alertUnexpectedError(String message, Throwable error) {
		LOG.error(message, error);
	}
}
