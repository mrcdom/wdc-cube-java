package br.com.wdc.framework.cube;

import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

import br.com.wdc.framework.commons.function.ThrowingSupplier;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.storage.ClientStorage;
import br.com.wdc.framework.commons.storage.InMemoryClientStorage;

public abstract class CubeApplication {
    
    private static final Log LOG = Log.getLogger(CubeApplication.class.getSimpleName());

	/** The presenters alive, by place id: replaced whole when a navigation is accepted, never changed in place. */
	protected volatile Map<Integer, CubePresenter> presenterMap;
	private final Supplier<Map<Integer, CubePresenter>> presenterMaps;

	protected CubePlace lastPlace;

	/** The address the application last published: read off the turn by a host that writes it to its client. */
	private volatile String fragment;

	/** Where the client is, when one object stands for it ({@link #useHost}); {@code null}: each hook's default. */
	private volatile ClientHost host;

	/**
	 * The turn of the actions of this application ({@link #runAction}). A monitor and its {@code wait}, not a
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

	/** The places an address can name, by name; the root among them. */
	private final Map<String, CubePlace> placesByName;
	private final CubePlace rootPlace;

	/** An application with no places, which never navigates. */
	protected CubeApplication() {
		this(List.of());
	}

	/**
	 * @param places every place an address can name, the root of their tree ({@link CubePlace#root}) among them. Listing
	 *               them loads the keys classes that declare them, so an address names a place whose class was never
	 *               used before.
	 * @throws IllegalArgumentException for two places with one name, for no root or more than one, and for a place of
	 *                                  another tree
	 */
	protected CubeApplication(List<CubePlace> places) {
		this(places, ConcurrentHashMap::new);
	}

	/**
	 * @param places        as in {@link #CubeApplication(List)}
	 * @param presenterMaps makes each map of the presenters alive: the first one here, then one at each navigation's
	 *                      commit and at the release. It is given to the constructor, so no method of a subclass runs
	 *                      before the subclass is made.
	 */
	protected CubeApplication(List<CubePlace> places, Supplier<Map<Integer, CubePresenter>> presenterMaps) {
		this.presenterMaps = Objects.requireNonNull(presenterMaps, "presenterMaps");
		var byName = new LinkedHashMap<String, CubePlace>();
		var roots = new ArrayList<CubePlace>();
		for (var place : places) {
			if (place == null || place.isUnresolved()) {
				throw new IllegalArgumentException("An application lists the places of its tree: " + place);
			}
			if (byName.putIfAbsent(place.getName(), place) != null) {
				throw new IllegalArgumentException("Two places with the same name: " + places);
			}
			if (place.getParent() == null) {
				roots.add(place);
			}
		}
		if (!byName.isEmpty() && roots.size() != 1) {
			throw new IllegalArgumentException(
					"The places have one root, and only one: " + (roots.isEmpty() ? "none" : roots));
		}
		var root = roots.isEmpty() ? null : roots.get(0);
		var strangers = new ArrayList<CubePlace>();
		for (var place : byName.values()) {
			if (place.getRoot() != root) {
				strangers.add(place);
			}
		}
		if (!strangers.isEmpty()) {
			throw new IllegalArgumentException("Places of another tree: " + strangers);
		}
		this.placesByName = Collections.unmodifiableMap(byName);
		this.rootPlace = root;
		this.presenterMap = this.createPresenterMap();
	}

	/**
	 * Releases every presenter, the deepest first. The map of the presenters alive is replaced at once, as a
	 * navigation's commit replaces it: whoever reads it meanwhile finds either every presenter or none. Then the calls
	 * of the deliveries stop: the ones running are interrupted, the ones waiting run nothing, and none of their answers
	 * is applied.
	 */
	public void release() {
		var released = this.presenterMap;
		this.presenterMap = this.createPresenterMap();

		var presenterIds = new ArrayList<Integer>(released.keySet());
		presenterIds.sort(Comparator.reverseOrder());

		for (var presenterId : presenterIds) {
			var presenter = released.get(presenterId);
			if (presenter instanceof AbstractPresenter<?, ?> leaving) {
				// its children first, then itself
				leaving.leave();
			} else if (presenter != null) {
				try {
					presenter.release();
				} catch (Exception caught) {
				    LOG.error("releasing " + presenter.getClass().getSimpleName() + ": " + caught.getMessage());
				}
				this.presenterReleased(presenter);
			}
		}

		this.stopDeliveries();
	}

	/**
	 * Runs the body of an action, one at a time per application: an action that starts while another one runs (two
	 * clicks on "Buy" while the first waits on the network) waits for it. No action sees another one's state halfway,
	 * and a double click makes two purchases one after the other, never interleaved. The actions that wait run in the
	 * order they arrived: a click and then Back run in that order. An action that runs another one, on the same thread,
	 * runs it at once.
	 */
	public final void runAction(Runnable body) {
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
	 * Runs {@code body} as the application's action when no other is in progress or waiting, and tells whether it ran:
	 * for a caller that must not wait for the turn and tries again later (the remote host's flush, which writes the
	 * screen with its derived fields only between two actions). Inside an action, on its thread, it runs at once, as
	 * {@link #runAction} does.
	 */
	public final boolean tryRunAction(Runnable body) {
		synchronized (this.actionMonitor) {
			var current = Thread.currentThread();
			if (this.actionThread == current) {
				this.actionDepth++;
			} else if (this.actionThread == null && this.nextTurn == this.turnNow) {
				this.nextTurn++;
				this.actionThread = current;
				this.actionDepth = 1;
			} else {
				return false;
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
		return true;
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

	private final List<Runnable> navigationAccepted = new CopyOnWriteArrayList<>();

	private final List<Consumer<PresenterBase>> presenterReleased = new CopyOnWriteArrayList<>();
	private int deliveriesPending;
	private int deliveriesRunning;
	/** Set by {@link #release}: a delivery runs nothing more, and gives no answer. */
	private boolean deliveriesStopped;
	/** The threads running a delivery's call now, interrupted by {@link #release}. */
	private final Set<Thread> deliveryThreads = new HashSet<>();
	private final Set<Runnable> deliveriesUnsettled = new HashSet<>();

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
		synchronized (this.deliveryMonitor) {
			if (this.deliveriesStopped) {
				// released: a call started now has no one to answer
				return;
			}
			if (counted) {
				this.deliveriesPending++;
			}
		}
		var settled = new AtomicBoolean(!counted);
		Runnable[] self = new Runnable[1];
		Runnable settle = () -> {
			if (settled.compareAndSet(false, true)) {
				synchronized (this.deliveryMonitor) {
					this.deliveriesUnsettled.remove(self[0]);
				}
				this.deliverySettled();
			}
		};
		self[0] = settle;
		if (counted) {
			synchronized (this.deliveryMonitor) {
				this.deliveriesUnsettled.add(settle);
			}
		}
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
				if (!this.takeDeliverySlot()) {
					settle.run();
					return;
				}
				try {
					value = call.getThrows();
				} finally {
					this.giveDeliverySlot();
				}
			} catch (Exception caught) {
				failure = caught;
			}
			if (this.deliveriesStopped()) {
				// released while the call ran: its answer is for no one
				settle.run();
				return;
			}
			final T outcome = value;
			final Exception outcomeFailure = failure;
			this.dispatch(() -> {
				try {
					this.runAction(() -> answer.accept(outcome, outcomeFailure));
				} finally {
					settle.run();
				}
			});
		} catch (RuntimeException | Error e) {
			settle.run();
			throw e;
		}
	}

	/**
	 * Applies a delivery's report in a turn of the actions ({@link Delivery.Progress#report}), from a thread of its
	 * own, so the call that reported goes on without waiting for the turn. Nothing runs once the application is
	 * released.
	 */
	final void deliverReport(Runnable apply) {
		if (this.deliveriesStopped()) {
			return;
		}
		this.startOffTurn(() -> {
			if (!this.deliveriesStopped()) {
				this.dispatch(() -> this.runAction(apply));
			}
		});
	}

	/** Waits for a slot to run a call: {@code false} when the application was released meanwhile, and none is taken. */
	private boolean takeDeliverySlot() throws InterruptedException {
		synchronized (this.deliveryMonitor) {
			while (!this.deliveriesStopped && this.deliveriesRunning >= MAX_DELIVERIES_RUNNING) {
				this.deliveryMonitor.wait();
			}
			if (this.deliveriesStopped) {
				return false;
			}
			this.deliveriesRunning++;
			this.deliveryThreads.add(Thread.currentThread());
			return true;
		}
	}

	private void giveDeliverySlot() {
		synchronized (this.deliveryMonitor) {
			this.deliveriesRunning--;
			this.deliveryThreads.remove(Thread.currentThread());
			if (this.deliveriesStopped) {
				// an interruption the release sent is the call's: a pooled thread takes none to its next task
				Thread.interrupted();
			}
			this.deliveryMonitor.notifyAll();
		}
	}

	private boolean deliveriesStopped() {
		synchronized (this.deliveryMonitor) {
			return this.deliveriesStopped;
		}
	}

	/**
	 * The application was released: the calls running are interrupted, the ones waiting run nothing, and a delivery
	 * whose call never started (a host that dropped it) is settled. A thread is interrupted while it holds its slot,
	 * under the monitor it gives the slot back with, so the interruption reaches only the call it was meant for.
	 */
	private void stopDeliveries() {
		List<Runnable> unsettled;
		synchronized (this.deliveryMonitor) {
			this.deliveriesStopped = true;
			for (var thread : this.deliveryThreads) {
				if (thread != Thread.currentThread()) {
					thread.interrupt();
				}
			}
			unsettled = new ArrayList<>(this.deliveriesUnsettled);
			this.deliveryMonitor.notifyAll();
		}
		unsettled.forEach(Runnable::run);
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
		var installed = this.host;
		if (installed != null) {
			installed.startOffTurn(call);
			return;
		}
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
		var installed = this.host;
		if (installed != null) {
			installed.deliveriesSettled();
		}
	}

	// :: The client's files

	/** The files a local view kept for a presenter to read ({@link #keepClientFile}), by their id. */
	private final Map<String, KeptFile> keptFiles = new ConcurrentHashMap<>();

	private final AtomicLong keptFileIds = new AtomicLong();

	private record KeptFile(ChosenFile file, ThrowingSupplier<byte[]> content) {
	}

	/**
	 * Keeps a file the user chose in a local view (Vaadin, SWT, teavm.web), for a presenter to read: the view sends the
	 * {@link ChosenFile} this answers in its event, as a remote client sends the ones it keeps. A file read whole is
	 * forgotten; one never read goes with the application.
	 */
	public ChosenFile keepClientFile(String name, String type, long size, ThrowingSupplier<byte[]> content) {
		var file = new ChosenFile("k" + this.keptFileIds.incrementAndGet(), name, size, type == null ? "" : type);
		this.keptFiles.put(file.id(), new KeptFile(file, Objects.requireNonNull(content, "content")));
		return file;
	}

	/**
	 * Asks for the content of a file the user chose ({@link ChosenFile}), at most {@code limit} bytes, and answers the
	 * call that waits for it: what a {@link Delivery} starts with, {@code photo.start(app.clientFile(file, max))}. The
	 * request goes at once — a remote client is asked in the answer to the message whose action asked — and the call,
	 * off the turn of the actions, waits for the content to come (a remote client sends it in pieces on its
	 * connection). The client forgets the file once it was read whole.
	 * <p>
	 * The call fails with a {@link ClientFileException}: the file is larger than {@code limit} (by the size the client
	 * told, then by what it sends), the client cannot read it or no longer holds it, or this host takes no files.
	 * </p>
	 */
	public final ThrowingSupplier<byte[]> clientFile(ChosenFile file, long limit) {
		if (file.size() > limit) {
			return () -> {
				throw new ClientFileException(ClientFileException.Reason.TOO_LARGE,
						file.name() + ": " + file.size() + " bytes, more than " + limit);
			};
		}
		var call = this.requestClientFile(file, limit, false);
		return () -> {
			this.requireOffTurn();
			var content = call.getThrows();
			if (content.length > limit) {
				throw new ClientFileException(ClientFileException.Reason.TOO_LARGE,
						file.name() + ": more than " + limit + " bytes");
			}
			return content;
		};
	}

	/**
	 * Asks for the first {@code bytes} bytes of a file the user chose, or all of it when it is shorter — to check what
	 * it is by its content before reading it whole — as {@link #clientFile} asks for the whole. The client keeps the
	 * file.
	 */
	public final ThrowingSupplier<byte[]> clientFileHead(ChosenFile file, int bytes) {
		var call = this.requestClientFile(file, bytes, true);
		return () -> {
			this.requireOffTurn();
			var content = call.getThrows();
			return content.length > bytes ? Arrays.copyOf(content, bytes) : content;
		};
	}

	/**
	 * Asks for the content of a file the user chose — at most {@code limit} bytes, or the first {@code limit} with
	 * {@code head} — and answers the call that waits for it; a file read whole is forgotten. By default, from the files
	 * a local view kept ({@link #keepClientFile}); a remote host asks its client. A file kept here is read here, with a
	 * host or without one.
	 */
	protected ThrowingSupplier<byte[]> requestClientFile(ChosenFile file, long limit, boolean head) {
		var installed = this.host;
		if (installed != null && !this.keptFiles.containsKey(file.id())) {
			// a file kept here is read here, host or not
			return installed.requestClientFile(file, limit, head);
		}
		return () -> {
			var kept = head ? this.keptFiles.get(file.id()) : this.keptFiles.remove(file.id());
			if (kept == null) {
				throw new ClientFileException(ClientFileException.Reason.GONE, file.name() + ": not held");
			}
			try {
				return kept.content().getThrows();
			} catch (Exception e) {
				throw new ClientFileException(ClientFileException.Reason.UNREADABLE,
						file.name() + ": " + e.getMessage());
			}
		};
	}

	private void requireOffTurn() {
		synchronized (this.actionMonitor) {
			if (this.actionThread == Thread.currentThread()) {
				throw new IllegalStateException("A client's file is waited for off the turn of the actions, in a Delivery");
			}
		}
	}

	/**
	 * Deciphers a value a remote client ciphered with the key of its connection ({@link FormParam#ciphered}). Only an
	 * application with remote clients has such a key.
	 *
	 * @throws UnsupportedOperationException in an application with no remote client
	 */
	public String decipherClientValue(String b64Text) {
		var installed = this.host;
		if (installed != null) {
			return installed.decipherClientValue(b64Text);
		}
		// an application with no remote client never gets a ciphered value: one that does is the server's mistake
		throw new UnsupportedOperationException("This application takes no ciphered values");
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

	/**
	 * Tells {@code listener} of each presenter released, by a navigation, by {@link #release} or, for a child
	 * ({@link ChildPresenter}), by its owner or a failed navigation's undo, after its own
	 * {@code release()} ({@link Dialogs}).
	 */
	final void whenPresenterReleased(Consumer<PresenterBase> listener) {
		this.presenterReleased.add(listener);
	}

	/** {@code presenter} was released: tells the listeners, each one whatever failed before it. */
	final void presenterReleased(PresenterBase presenter) {
		for (var listener : this.presenterReleased) {
			try {
				listener.accept(presenter);
			} catch (Exception caught) {
				LOG.error("After releasing " + presenter.getClass().getSimpleName() + ": " + caught.getMessage());
			}
		}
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
		for (var listener : this.navigationAccepted) {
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

	/** Whether a failed navigation is on its way back on this thread, releasing what it made. */
	final boolean isGoingBack() {
		var running = this.navigation;
		return running != null && running.thread == Thread.currentThread() && running.isGoingBack();
	}

	/** The place of the last navigation accepted; {@code null} before the first. For the application's own host. */
	protected CubePlace getLastPlace() {
		return this.lastPlace;
	}

	public String getFragment() {
		return this.fragment;
	}

	/** Only the application that publishes its address writes it. */
	protected void setFragment(String fragment) {
		this.fragment = fragment;
	}

	/**
	 * Asks each presenter alive to write what it shows in {@code intent}, from the root down to the deepest (the last
	 * place's path), each in the order it writes: the address's parameters come in an order that depends on the path
	 * alone, whatever order the map of the presenters keeps.
	 */
	public void publishParameters(CubeIntent intent) {
		for (var presenter : this.presentersFromTheRoot()) {
			presenter.publishParameters(intent);
		}
	}

	/**
	 * The presenters alive, from the root down to the deepest: those of the last place's path in its order, then any
	 * other (none, once a navigation is accepted) by its place's id.
	 */
	private List<CubePresenter> presentersFromTheRoot() {
		var alive = this.presenterMap;
		var ordered = new ArrayList<CubePresenter>(alive.size());
		var onThePath = new HashSet<Integer>();
		var last = this.lastPlace;
		if (last != null) {
			for (var place : last.getPath()) {
				var presenter = alive.get(place.getId());
				if (presenter != null) {
					ordered.add(presenter);
					onThePath.add(place.getId());
				}
			}
		}
		if (ordered.size() < alive.size()) {
			var others = new TreeMap<Integer, CubePresenter>(alive);
			others.keySet()
					.removeAll(onThePath);
			ordered.addAll(others.values());
		}
		return ordered;
	}

	public void commitComputedState() {
		for (var presenter : this.presenterMap.values()) {
			if (presenter instanceof AbstractPresenter<?, ?> withChildren) {
				// its children's first (ChildPresenter), then its own
				withChildren.commitComputedStateWithChildren();
				continue;
			}
			try {
				presenter.commitComputedState();
			} catch (Exception caught) {
			    LOG.error("commitComputedState of " + presenter.getClass().getSimpleName() + ": " + caught.getMessage());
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

	/**
	 * Whether a navigation holds the slot: from the moment it takes it until the effects of its commit ran, or its rollback
	 * ended. What it changes meanwhile is a screen half built, or one its failure will undo: a host that writes off the
	 * turn of the actions (an action's progress) waits for it to end.
	 */
	public boolean isNavigating() {
		return this.navigation != null;
	}

	/**
	 * How many navigations have started, redirects included: a host that writes off the turn of the actions reads it
	 * before and after it builds a message, and does not send a screen a navigation started on meanwhile, even one that
	 * already ended.
	 */
	public long navigationsStarted() {
		return this.navigationsStarted;
	}

	/** Counted under the slot's monitor, read off it. */
	private volatile long navigationsStarted;

	/** Guards the slot, and wakes whoever waits for it ({@link #flip}). */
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

	/**
	 * The thread a probe's trial runs on, from its start until it was undone; {@code null} otherwise. It outlives each
	 * navigation of the trial: what runs after a redirect of it failed and gave the slot back is still the trial.
	 */
	volatile Thread trialThread;

	private boolean isInTrial() {
		return this.trialThread == Thread.currentThread();
	}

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
	public boolean flip(CubePlace target, CubeIntent intent) {
		if (target == null || target.getRoot() != this.getRootPlace()) {
			throw new IllegalArgumentException("The place '" + target + "' is not of this application's tree");
		}
		var current = this.navigation;
		if (current != null && current.thread == Thread.currentThread() && current.isCommitted()) {
			this.deferredNavigation = () -> this.flip(target, intent);
			return true;
		}
		var probe = this.probe;
		if (probe != null && current == null && !this.isInTrial()) {
			probe.beforeNavigation(this, target, intent);
		}
		var navigation = this.newNavigation();
		return navigation != null && navigation.execute(target, intent);
	}

	/** Goes to the place named in the address ({@code name?param=value}); see {@link #placeOf}. */
	public boolean flip(String address) {
		return this.flip(CubeIntent.parse(address));
	}

	/** Goes to the place the intent names, found by its name ({@link #placeOf}), with its parameters. */
	public boolean flip(CubeIntent intent) {
		var named = intent.getPlace();
		var place = this.placeOf(named != null ? named.getName() : null);
		intent.setPlace(place);
		return this.flip(place, intent);
	}

	/** The place named {@code placeName} among this application's places; the root when none has it. */
	public CubePlace placeOf(String placeName) {
		var found = placeName != null ? this.placesByName.get(placeName) : null;
		return found != null ? found : this.getRootPlace();
	}

	/** The places an address can name, the root among them. */
	public final Collection<CubePlace> getPlaces() {
		return this.placesByName.values();
	}

	/**
	 * Takes the slot for a new navigation: at once when it is free; as a redirect of the one that holds it, on its
	 * thread; after waiting for it, on another thread ({@link #flip}). {@code null} when it gave up.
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
			}
			// one of a probe's trial must not commit
			newContext.trial = this.isInTrial();
			this.navigationsStarted++;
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

	/**
	 * The root of the application's places: the first step of every navigation.
	 *
	 * @throws IllegalStateException in an application with no places
	 */
	public final CubePlace getRootPlace() {
		if (this.rootPlace == null) {
			throw new IllegalStateException(
					"The application has no places: give CubeApplication its place tree, with its root (CubePlace.root)");
		}
		return this.rootPlace;
	}

	/**
	 * The scope of the presenter at the root of the places, from which every scope on show is reached: what a host
	 * draws. {@code null} before the first navigation is accepted, and once the application is released.
	 */
	public final Scope rootScope() {
		var root = this.rootPlace == null ? null : this.presenterMap.get(this.rootPlace.getId());
		return root == null ? null : root.scope();
	}

	/**
	 * An action ended: publishes the address, which it may have changed. An action that ran inside a navigation, before
	 * its composition was accepted (a presenter's own, in {@code applyParameters}), publishes nothing: what it would
	 * publish is half made, and the navigation publishes when it ends, accepted or undone. One that ran inside a
	 * probe's trial publishes nothing either, even after a redirect of its own ended.
	 */
	final void actionEnded() {
		if (this.isInTrial()) {
			return;
		}
		var running = this.navigation;
		if (running != null && running.thread == Thread.currentThread() && !running.isCommitted()) {
			return;
		}
		this.updateHistory();
	}

	/** Publishes the address of what the application shows, where its host keeps one; nothing by default. */
	public void updateHistory() {
		var installed = this.host;
		if (installed != null) {
			installed.updateHistory();
		}
	}

	/**
	 * The client's network address, for what an action counts per address: a remote view's socket's; {@code null} for
	 * an application with no client elsewhere, or one whose actions go over the network, where the server reads it.
	 */
	public String getClientAddress() {
		var installed = this.host;
		return installed == null ? null : installed.clientAddress();
	}

	/**
	 * Installs the object that stands for the client ({@link ClientHost}): from then on the hooks it holds go to it.
	 * Once, in the constructor of the host's application.
	 */
	protected final void useHost(ClientHost host) {
		if (this.host != null) {
			throw new IllegalStateException("The application's host is installed already");
		}
		this.host = Objects.requireNonNull(host, "host");
	}

	/** What the next address published does to the history, {@code null} for a new entry: {@link #replaceHistoryEntry}. */
	volatile HistoryReplace historyReplace;

	/**
	 * The next address the application publishes takes the place of the current entry of the history, instead of adding
	 * one: a form that saves and goes elsewhere, a dialog closed, a tab switched. A presenter calls it in an action
	 * before the address changes ({@link CubeKeys#flipReplacing} for a navigation); the address is published at the end
	 * of the action or of the navigation, a redirect inside it included. Where the host keeps no history it is nothing.
	 */
	public void replaceHistoryEntry() {
		this.historyReplace = HistoryReplace.CURRENT;
	}

	/**
	 * {@link #replaceHistoryEntry}, and the next address takes the place of the entries just before the current one
	 * whose place is under {@code upTo} too ({@code getPath().contains(upTo)}): an action that ends a place with entries
	 * of its own (a record deleted from a dialog over it, after its tabs or its pages) leaves none of them for Back to
	 * return to. The address lands where the place began; when it is the entry before that one (the list the record was
	 * opened from), the history steps back onto it. With no entry before under {@code upTo}, it is
	 * {@link #replaceHistoryEntry}. {@link CubeKeys#flipReplacing(CubePlace)} for a navigation.
	 *
	 * @throws IllegalArgumentException for a place the application does not list
	 */
	public void replaceHistoryEntries(CubePlace upTo) {
		Objects.requireNonNull(upTo, "upTo");
		if (this.placesByName.get(upTo.getName()) != upTo) {
			throw new IllegalArgumentException("A place the application does not list: " + upTo);
		}
		var names = new ArrayList<String>();
		for (var place : this.placesByName.values()) {
			if (place.getPath()
					.contains(upTo)) {
				names.add(place.getName());
			}
		}
		this.historyReplace = new HistoryReplace(upTo, Set.copyOf(names));
	}

	/**
	 * What the address being published does to the history ({@link #replaceHistoryEntry},
	 * {@link #replaceHistoryEntries}), {@code null} for a new entry, and forgets it: the host's {@link #updateHistory}
	 * asks it once per publication.
	 */
	public HistoryReplace takeHistoryReplacement() {
		var replace = this.historyReplace;
		this.historyReplace = null;
		return replace;
	}

	/**
	 * Whether the address being published takes the place of the history's current entry, as
	 * {@link #takeHistoryReplacement}, for a host that replaces the current entry alone; and forgets it.
	 */
	public boolean takeHistoryReplace() {
		return this.takeHistoryReplacement() != null;
	}

	private final ClientStorage inMemorySession = new InMemoryClientStorage();

	private final ClientStorage inMemoryPersistent = new InMemoryClientStorage();

	/**
	 * What the application keeps on the client for the session: gone when the client closes (the browser's tab, the
	 * app's process). In memory unless the application gives another; a remote view's is kept in the user's browser.
	 */
	public ClientStorage clientSessionStore() {
		var installed = this.host;
		return installed == null ? this.inMemorySession : installed.sessionStore();
	}

	/**
	 * What the application keeps on the client across runs — through its {@link ClientStorage#secure} view, what must be
	 * ciphered at rest. In memory unless the application gives another: then it lasts as long as the application.
	 */
	public ClientStorage clientPersistentStore() {
		var installed = this.host;
		return installed == null ? this.inMemoryPersistent : installed.persistentStore();
	}

	private volatile ClientLocale clientLocale = ClientLocale.UNKNOWN;

	private volatile Clock fixedClock;

	/**
	 * The language and the time zone the client told: a remote view's browser, the device of a local view.
	 * {@link ClientLocale#UNKNOWN} until it tells them. They are the client's input, for what it is shown.
	 */
	public ClientLocale clientLocale() {
		return this.clientLocale;
	}

	/**
	 * What the client tells of its language and time zone (each value it leaves out is kept): when it changes,
	 * {@link #clientLocaleChanged} runs. The comparison, the change and the notice are one action of the application:
	 * an action in progress sees the language it started with, and two callers at once each see the other's value.
	 */
	public void setClientLocale(ClientLocale told) {
		Objects.requireNonNull(told, "told");
		this.runAction(() -> {
			var previous = this.clientLocale;
			var next = told.or(previous);
			if (next.equals(previous)) {
				return;
			}
			this.clientLocale = next;
			this.clientLocaleChanged(previous);
		});
	}

	/** The client's language or time zone changed from {@code previous}: by default nothing happens. */
	protected void clientLocaleChanged(ClientLocale previous) {
		// nothing by default
	}

	/**
	 * The clock of "now" and "today" for the presentation, in the client's time zone (the system's when the client told
	 * none): the system's, or the one {@link #setClock} fixed, whose instant it keeps — a test that fixes "now" still
	 * sees the zone come from the client, as in production.
	 */
	public Clock clock() {
		var zone = this.clientLocale.zoneOr(ZoneId.systemDefault());
		var fixed = this.fixedClock;
		return fixed != null ? fixed.withZone(zone) : Clock.system(zone);
	}

	/**
	 * Fixes the clock's instant (a test's {@code Clock.fixed(...)}), its zone still the client's; {@code null} gives back
	 * the system's.
	 */
	public void setClock(Clock clock) {
		this.fixedClock = clock;
	}
	
	/**
	 * The map of the presenters alive, made anew at each navigation's commit, by what the constructor was given: a
	 * concurrent one by default.
	 */
	protected final Map<Integer, CubePresenter> createPresenterMap() {
		return this.presenterMaps.get();
	}

	/**
	 * A failure nobody handled, such as one caught by a guarded action: the application shows it as it can. By default it
	 * is only logged, with {@code logger}, the logger of the code that caught it (a presenter's own class).
	 */
	public void alertUnexpectedError(Log logger, String message, Throwable error) {
		(logger != null ? logger : LOG).error(message, error);
	}
}
