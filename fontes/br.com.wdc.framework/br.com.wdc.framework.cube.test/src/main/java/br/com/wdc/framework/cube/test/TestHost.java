package br.com.wdc.framework.cube.test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

import br.com.wdc.framework.commons.function.ThrowingSupplier;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.serialization.JsonStreamWriter;
import br.com.wdc.framework.commons.storage.ClientStorage;
import br.com.wdc.framework.commons.storage.InMemoryClientStorage;
import br.com.wdc.framework.cube.ChosenFile;
import br.com.wdc.framework.cube.ClientFileException;
import br.com.wdc.framework.cube.ClientHost;
import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.ScopesProp;
import br.com.wdc.framework.cube.remote.ScopeSerializer;

/**
 * The client of an application under test: no view, no server. The test application installs it in its constructor:
 *
 * <pre>
 * public class PetShopTestApplication extends PetShopApplication {
 *     public final TestHost host = new TestHost(this);
 *
 *     public PetShopTestApplication(ActionsOf actions) {
 *         super(actions);
 *         this.useHost(this.host);
 *     }
 * }
 * </pre>
 * <ul>
 * <li>The calls off the turn of the actions — a {@code Delivery}'s call and each of its reports — run at once, on the
 * caller's thread, so a test sees an answer when the action that asked returns. After {@link #hold()} they wait, in
 * the order they came, for the test to run them: {@link #runHeld}, {@link #runHeldOffTurn}, {@link #runAllHeld}.</li>
 * <li>The history records each address the application publishes ({@link #history()}).</li>
 * <li>Each scope on show is written as the remote host writes it ({@code ScopeSerializer}), whole the first time and
 * then what changed, when a navigation is accepted and after each action: a scope that could not go to a client fails
 * the test that shows it, naming the prop.</li>
 * <li>The client's storages are in memory; the client's address is {@code null} unless the test sets it.</li>
 * <li>The clock's instant is fixed at {@link #NOW}, and the client is {@link #LOCALE}, whose zone is the clock's as in
 * production: a test that sets another locale sees "today" move with it. The application's {@code clock()} is the one
 * the actions it runs in the process run at ({@code SessionApplication.ActionsOf}): the presentation and its actions
 * share one "now". A test sets others on the application ({@code app.setClock(null)} gives back the system's).</li>
 * <li>A value the client ciphered is deciphered by the function the test gives ({@link #TestHost(CubeApplication,
 * UnaryOperator)}), so a test proves the presentation deciphers it; with none, values go as they are.</li>
 * </ul>
 * A file the user chose is one the test keeps on the application ({@code app.keepClientFile(...)}).
 */
public final class TestHost implements ClientHost {

    /** The moment the clock of an application under test stands at. */
    public static final Instant NOW = Instant.parse("2026-01-15T12:00:00Z");

    /** The language and time zone of the client of an application under test. */
    public static final ClientLocale LOCALE = new ClientLocale("en-US", "UTC");

    private final CubeApplication app;
    private final TestHistory history = new TestHistory();
    private final ClientStorage sessionStore;
    private final ClientStorage persistentStore;
    private final UnaryOperator<String> decipher;
    /** The stamp each scope on show was last written at. */
    private final Map<Scope, Long> writtenAt = new WeakHashMap<>();
    private volatile String clientAddress;
    private volatile List<Runnable> held;
    /** The held calls started already, by their index: each runs once, whatever the order the test runs them in. */
    private final Set<Integer> started = ConcurrentHashMap.newKeySet();

    /**
     * The host of {@code app}, which installs it ({@code useHost}); fixes its clock's instant and its client's locale.
     * A value the client ciphered goes as it is.
     */
    public TestHost(CubeApplication app) {
        this(app, UnaryOperator.identity());
    }

    /** {@link #TestHost(CubeApplication)}, with what deciphers a value the client ciphered. */
    public TestHost(CubeApplication app, UnaryOperator<String> decipher) {
        this(app, decipher, new InMemoryClientStorage(), new InMemoryClientStorage());
    }

    /**
     * {@link #TestHost(CubeApplication, UnaryOperator)}, with the client's storages: a test that opens a second page
     * of the same client hands it the storages of the first.
     */
    public TestHost(CubeApplication app, UnaryOperator<String> decipher, ClientStorage sessionStore,
            ClientStorage persistentStore) {
        this.app = Objects.requireNonNull(app, "app");
        this.decipher = Objects.requireNonNull(decipher, "decipher");
        this.sessionStore = Objects.requireNonNull(sessionStore, "sessionStore");
        this.persistentStore = Objects.requireNonNull(persistentStore, "persistentStore");
        app.setClock(Clock.fixed(NOW, ZoneOffset.UTC));
        app.setClientLocale(LOCALE);
    }

    /** The addresses the application published. */
    public TestHistory history() {
        return this.history;
    }

    /**
     * Starts the application at {@code address}, as a page opened there: it is the history's first entry, and the
     * application goes there.
     *
     * @return whether the navigation was accepted
     */
    public boolean startAt(String address) {
        this.history.start(address);
        return this.app.flip(address);
    }

    /**
     * Goes back one entry of the history, as the browser's Back: the application goes to that address.
     *
     * @return whether the navigation was accepted
     * @throws AssertionError when the history is at its first entry
     */
    public boolean back() {
        return this.app.flip(this.history.stepBack());
    }

    /** The client's address the application's actions count, from now on. */
    public TestHost withClientAddress(String address) {
        this.clientAddress = address;
        return this;
    }

    // :: The calls off the turn

    /** From now on, the calls off the turn wait for the test, which runs them in the order it chooses. */
    public void hold() {
        if (this.held == null) {
            this.held = Collections.synchronizedList(new ArrayList<>());
        }
    }

    /** How many calls were held since {@link #hold()}, run or not. */
    public int heldCount() {
        var calls = this.held;
        return calls == null ? 0 : calls.size();
    }

    /**
     * Runs the held call at {@code index} on the caller's thread: from inside another held call, or from the test's.
     * An answer or a report then waits for its turn of the actions, as it would.
     */
    public void runHeld(int index) {
        this.heldCall(index)
                .run();
    }

    /**
     * Runs the held call at {@code index} on a thread of its own, off the turn of the actions, and waits for it. What
     * the call threw (an assertion of the test included) is thrown here, to the test.
     */
    public void runHeldOffTurn(int index) throws InterruptedException {
        var call = this.heldCall(index);
        var failure = new AtomicReference<Throwable>();
        var thread = new Thread(() -> {
            try {
                call.run();
            } catch (Throwable thrown) {
                failure.set(thrown);
            }
        }, "held-off-turn");
        thread.start();
        thread.join();
        var thrown = failure.get();
        if (thrown instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (thrown instanceof Error error) {
            throw error;
        }
        if (thrown != null) {
            throw new IllegalStateException("A held call failed", thrown);
        }
    }

    /**
     * Runs the calls held and not started yet, in the order they came, each on a thread of its own, and those they hold
     * in turn, until none is left; a call the test ran already, in any order, is not run again. The calls go on being
     * held afterwards.
     */
    public void runAllHeld() throws InterruptedException {
        for (var index = this.nextNotStarted(); index >= 0; index = this.nextNotStarted()) {
            this.runHeldOffTurn(index);
        }
    }

    /** The first held call not started yet; {@code -1} when every one did. */
    private int nextNotStarted() {
        for (int index = 0; index < this.heldCount(); index++) {
            if (!this.started.contains(index)) {
                return index;
            }
        }
        return -1;
    }

    private Runnable heldCall(int index) {
        var calls = this.held;
        if (calls == null) {
            throw new AssertionError("No call is held: hold() first");
        }
        if (index < 0 || index >= calls.size()) {
            throw new AssertionError("No held call " + index + ": " + calls.size() + " held");
        }
        var call = calls.get(index);
        return () -> {
            this.started.add(index);
            call.run();
        };
    }

    // :: ClientHost

    @Override
    public void startOffTurn(Runnable call) {
        var calls = this.held;
        if (calls != null) {
            calls.add(call);
            return;
        }
        call.run();
    }

    /** The test keeps the files the user chose on the application; a file not kept there is gone. */
    @Override
    public ThrowingSupplier<byte[]> requestClientFile(ChosenFile file, long limit, boolean head) {
        return () -> {
            throw new ClientFileException(ClientFileException.Reason.GONE, file.name() + ": not held");
        };
    }

    @Override
    public void deliveriesSettled() {
        // NOOP: nothing waits for the deliveries
    }

    /** Deciphered by the test's function; as it is without one. */
    @Override
    public String decipherClientValue(String b64Text) {
        return this.decipher.apply(b64Text);
    }

    @Override
    public ClientStorage sessionStore() {
        return this.sessionStore;
    }

    @Override
    public ClientStorage persistentStore() {
        return this.persistentStore;
    }

    @Override
    public void updateHistory() {
        var replace = this.app.takeHistoryReplacement();
        this.history.publish(this.app.newIntent()
                .toString(), replace);
        this.writeScopes();
    }

    /**
     * Writes what changed in the scopes on show since they were last written, and lets go of the text.
     *
     * @throws AssertionError when one cannot be written, naming the prop
     */
    private synchronized void writeScopes() {
        var root = this.app.rootScope();
        if (root != null) {
            this.writeScope(root, Collections.newSetFromMap(new IdentityHashMap<>()));
        }
    }

    private void writeScope(Scope scope, Set<Scope> seen) {
        if (!seen.add(scope)) {
            return;
        }
        var now = Scope.stamp();
        try {
            new ScopeSerializer(new JsonStreamWriter(), (name, inner) -> name).write(scope, "test",
                    this.writtenAt.getOrDefault(scope, -1L));
        } catch (RuntimeException failed) {
            throw new AssertionError("A remote client could not be shown this screen: " + failed.getMessage(), failed);
        }
        this.writtenAt.put(scope, now);
        for (var prop : scope.props()) {
            if (prop.get() instanceof Scope inner) {
                this.writeScope(inner, seen);
            } else if (prop instanceof ScopesProp<?> rows) {
                rows.get()
                        .forEach(row -> this.writeScope(row, seen));
            }
        }
    }

    @Override
    public String clientAddress() {
        return this.clientAddress;
    }
}
