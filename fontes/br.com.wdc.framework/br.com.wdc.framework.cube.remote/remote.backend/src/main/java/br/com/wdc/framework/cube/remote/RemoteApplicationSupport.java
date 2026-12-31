package br.com.wdc.framework.cube.remote;

import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

import org.apache.commons.lang3.mutable.MutableBoolean;

import com.google.gson.stream.JsonWriter;

import br.com.wdc.framework.commons.function.ThrowingSupplier;
import br.com.wdc.framework.commons.gson.JsonExtensibleObjectOutput;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import br.com.wdc.framework.commons.serialization.JsonStreamWriter;
import br.com.wdc.framework.commons.storage.ClientStorage;
import br.com.wdc.framework.cube.ChosenFile;
import br.com.wdc.framework.cube.ClientHost;
import br.com.wdc.framework.cube.ClientInputException;
import br.com.wdc.framework.cube.Download;
import br.com.wdc.framework.cube.HistoryReplace;
import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.Scope;

/**
 * Reusable implementation of the {@link RemoteApplication} contract.
 * <p>
 * Concrete application classes (e.g., StoreApplicationImpl) delegate
 * all remote infrastructure to an instance of this class.
 * <p>
 * This class manages: WebSocket session, dirty view tracking, flush logic,
 * dispatch/response phases, browser presenter, data security, and lifecycle.
 */
public class RemoteApplicationSupport {

    /**
     * Callback interface for host-specific operations that the support
     * class cannot implement generically.
     */
    public interface Host {
        CubeApplication getCubeApp();

        @SuppressWarnings("java:S1452")
        RemoteApplicationRegistry<?> getRegistry();

        void performGo(CubeIntent intent);

        boolean isAuthenticated();
    }

    private static final Log LOG = Log.getLogger(RemoteApplicationSupport.class);

    public static final Duration DEFAULT_LIFE_SPAN = Duration.ofMinutes(3);

    /**
     * The session was made from a message, and the answer to it has not gone yet: no write goes before it, so the
     * client gets the screen with the answer that makes the session, and after it.
     */
    private volatile boolean creationAnswerDue;

    /** The session's first navigation is still to run, with the first answer ({@link #startIfDue}), and where it goes. */
    private boolean startDue;
    private String startPath;

    /**
     * How long a session that does not outlive its connection ({@link RemoteApplication#keepsSessionWithoutConnection})
     * waits for its client once its socket closed: a network that drops for a moment does not cost the page its session,
     * nor its place on a host with a limit to them.
     */
    public static final Duration GRACE_AFTER_DROP = Duration.ofSeconds(30);
    /**
     * The key under which the dispatcher hands a session being made the address of its handshake ({@code path}): where
     * it goes when the message it is made from names none.
     */
    public static final String HANDSHAKE_PATH = "wdc.handshakePath";

    // :: State

    private final String id;
    private final Host host;
    private final RemoteAppSecurity security;

    private Duration lifeSpan = DEFAULT_LIFE_SPAN;
    private volatile long expireMoment;
    /** Whether the life was cut to the wait for the client ({@link #shortenLife}) and not given back since. */
    private volatile boolean waitsAfterDrop;
    private RemoteDataSecurity dataSecurity;
    private transient volatile @SuppressWarnings("java:S2065") WebSocketConnection wsSession;

    /** Whether the session's first answer was drawn; under the message lock. */
    private boolean creationAnswered;
    /**
     * The client's address: of the socket attached, or of the last one while none is; {@code null} while no socket that
     * knew it was ever attached.
     */
    private volatile String clientAddress;
    private final Object wsSessionLock = new Object();
    /** Let go of ({@link #release}, {@link #claimIfIdle}); guarded by {@link #wsSessionLock}. */
    private boolean released;
    /** {@link #release} ran: what the session holds is let go of once. */
    private final AtomicBoolean releaseDone = new AtomicBoolean();

    private RemoteBrowserPresenter browserPresenter;
    private RemoteApplication owner;
    private final Map<String, RemoteViewImpl> dirtyViewMap = new ConcurrentHashMap<>();
    private final Map<String, RemoteViewImpl> viewMap = new ConcurrentHashMap<>();
    /** The view of each scope drawn for the client. */
    private final Map<Scope, RemoteViewImpl> scopeViewMap = Collections.synchronizedMap(new IdentityHashMap<>());
    /** The scope class each {@code CLASS_ID} was first drawn under, the browser's included; under the map's lock. */
    private final Map<String, String> classOfId = new HashMap<>(
            Map.of(RemoteBrowserPresenter.BrowserScope.CLASS_ID, RemoteBrowserPresenter.BrowserScope.class.getName()));
    private final ConcurrentLinkedQueue<String> releasedViews = new ConcurrentLinkedQueue<>();
    /**
     * The largest request id taken. Two connections of the session can hand over the same request at once — the one a
     * reconnection replaced, still delivering it, and the new one, to which the client sent it again — so taking an id
     * is one atomic step: only one of them carries the request out.
     */
    private final AtomicLong lastRequestId = new AtomicLong(-1);
    /** The largest request id whose events were carried out: what a message tells the client was run. */
    private final AtomicLong lastRunRequestId = new AtomicLong(-1);
    /**
     * The next write carries every live view ({@code activeViews}): set by a reconnection, since what was sent to the
     * dead connection — views released, among them — may never have arrived.
     */
    private volatile boolean activeViewsDue;
    /** The address the last message carried; {@code null} after a reconnection, so that the new connection gets it. */
    private String lastSentFragment;
    /**
     * How many times the address was published ({@link #updateHistory}, in the turn of the actions): a message carries
     * it when it was published since the last one that did ({@link #sentPublications}), even if it is the same. A count,
     * not a flag, so that a write off the turn never takes a publication made while it was written as sent.
     */
    private volatile long publications;
    /** The address last published, signed; written in the turn of the actions, read by any write. */
    private volatile String address;
    /** The publications the last message that carried the address had seen; under the write lock. */
    private long sentPublications;
    /**
     * The last publication whose address takes the place of the history's current entry
     * ({@link CubeApplication#replaceHistoryEntry}), and what it does to the history, in one value written and read
     * whole: a message that carries a publication up to it, and after the one the last message carried, says so
     * ({@code uriReplace}, and with a place {@code uriReplaceUnder}, the names of the places under it).
     */
    private volatile Replacing replacing;

    /** A publication whose address takes the place of the history's current entry, and how. */
    private record Replacing(long publication, HistoryReplace how) {
    }
    private int instanceIdGen = 1;

    /**
     * One message at a time, from its start to its answer: a handshake, the start of the session, another message and
     * a flush never come between a message's events and its answer. Taken first, before the application's turn, and
     * never inside it. The flush only tries it, so that a slow action holds back its own session, not the flush of
     * every other; finding it taken while a message's events run ({@link #dispatching}), it writes their progress
     * under {@link #writeLock} alone.
     */
    private final ReentrantLock messageLock = new ReentrantLock();

    /**
     * One message is written at a time: the answer to a request and the background flush both take the dirty views
     * and write them. A view born while a scope is being written goes in the message that refers to it, instead of
     * in the other writer's, which a client could read before the reference.
     */
    private final ReentrantLock writeLock = new ReentrantLock();

    /** The presenters' computed state waits for a turn of the actions an action held when the last write was made. */
    private volatile boolean computedDue;

    /** The last message told the client that more is coming ({@code "pending": true}). */
    private volatile boolean pendingAnnounced;
    private final AtomicBoolean dirtyQueued = new AtomicBoolean(false);
    /** Starts a gap back, so the first wake-up is never taken for one too close to the last. */
    private volatile long lastWakeupNanos = System.nanoTime() - RemoteApplicationRegistry.WAKEUP_MIN_GAP_NANOS;
    private volatile boolean processingSubmit;
    /** A request's events are being carried out: what the presenters compute from the navigation may be halfway. */
    private volatile boolean dispatching;

    private final RemoteClientStorage clientStorage = new RemoteClientStorage();

    /** The files the application reads from its client, asked in the next message. */
    private final RemoteClientFiles clientFiles = new RemoteClientFiles(this::enqueueFlush);

    /** The downloads the session's scopes offered its client. */
    private final RemoteDownloads downloads;

    // :: Constructor

    public RemoteApplicationSupport(String id, Host host, RemoteAppSecurity security) {
        this.id = id;
        this.host = host;
        this.security = security;
        this.downloads = new RemoteDownloads(id, security);
    }

    /**
     * Must be called after the host's CubeApplication constructor has completed
     * (i.e., after presenterMap is initialized).
     */
    public void postConstruct(RemoteApplication owner) {
        this.expireMoment = System.currentTimeMillis() + lifeSpan.toMillis();
        this.dataSecurity = new RemoteDataSecurity();
        this.clientStorage.init(this.dataSecurity);
        this.clientStorage.onChange(this::storageChanged);
        this.owner = owner;
        this.browserPresenter = new RemoteBrowserPresenter(owner);
        this.putView(this.browserPresenter.getView());
        this.browserPresenter.scope().changed();
    }

    /**
     * The client as its application's hooks see it ({@link CubeApplication#useHost}): the loads on virtual threads, the
     * files and the ciphered values from this connection, what the browser keeps, the address and the client's network
     * address.
     */
    public ClientHost clientHost() {
        return new ClientHost() {
            @Override
            public void startOffTurn(Runnable call) {
                Thread.ofVirtual()
                        .name("remote-delivery")
                        .start(call);
            }

            @Override
            public ThrowingSupplier<byte[]> requestClientFile(ChosenFile file, long limit, boolean head) {
                return RemoteApplicationSupport.this.requestClientFile(file, limit, head);
            }

            @Override
            public void deliveriesSettled() {
                RemoteApplicationSupport.this.deliveriesSettled();
            }

            @Override
            public String decipherClientValue(String b64Text) {
                return getDataSecurity().b64Decipher(b64Text);
            }

            @Override
            public ClientStorage sessionStore() {
                return getClientStorage().session();
            }

            @Override
            public ClientStorage persistentStore() {
                return getClientStorage().persistent();
            }

            @Override
            public void updateHistory() {
                RemoteApplicationSupport.this.updateHistory();
            }

            @Override
            public String clientAddress() {
                return getClientAddress();
            }
        };
    }

    // :: Identity

    public String getId() {
        return this.id;
    }

    // :: Lifecycle

    /**
     * How long the session lives past its last message. None, or not above zero, is {@link #DEFAULT_LIFE_SPAN}: a
     * registry whose sessions do not outlive their connection ({@link RemoteApplicationRegistry#isImmediateRelease})
     * still gives a connected session its whole life.
     */
    public void setLifeSpan(Duration lifeSpan) {
        this.lifeSpan = lifeSpan != null && lifeSpan.isPositive() ? lifeSpan : DEFAULT_LIFE_SPAN;
    }

    /** Gives the session its whole life again, from now. */
    public void extendLife() {
        this.waitsAfterDrop = false;
        this.expireMoment = System.currentTimeMillis() + lifeSpan.toMillis();
    }

    /**
     * Leaves the session at most {@link #GRACE_AFTER_DROP} more, from now: its socket closed, and it does not outlive its
     * connection. The registry's sweep releases it once past it, unless its client connected again.
     */
    public void shortenLife() {
        this.waitsAfterDrop = true;
        this.expireMoment = Math.min(this.expireMoment, System.currentTimeMillis() + GRACE_AFTER_DROP.toMillis());
    }

    /**
     * Whether the life was cut to the wait for the client and not given back since: one that came to outlive its
     * connection meanwhile (a sign-in that ended after the drop) gets its whole life.
     */
    public boolean waitsAfterDrop() {
        return this.waitsAfterDrop;
    }

    public boolean isExpired(long now) {
        return this.expireMoment < now;
    }

    /**
     * Lets go of the application once, whatever comes to it first (a close, the expiry, its client gone elsewhere): no
     * socket attaches to the session from now on, its browser presenter is released, then {@code releaseApp} releases
     * the application itself (its presenters), and the session leaves the registry. The application's
     * {@code release()} calls it: {@code this.support.release(super::release)}.
     */
    public void release(Runnable releaseApp) {
        if (!this.releaseSession()) {
            return;
        }
        try {
            releaseApp.run();
        } catch (RuntimeException caught) {
            LOG.error("Releasing remote session {}", RemoteAppSecurity.logName(this.id), caught);
        } finally {
            if (this.host.getCubeApp() instanceof RemoteApplication app) {
                this.host.getRegistry()
                        .remove(this.id, app);
            }
        }
    }

    /**
     * Lets go of the session: no socket attaches to it from now on, and its browser presenter is released — once.
     *
     * @return {@code true} the first time; {@code false} when it was released already, and the caller has nothing to do
     */
    private boolean releaseSession() {
        synchronized (this.wsSessionLock) {
            this.released = true;
        }
        if (!this.releaseDone.compareAndSet(false, true)) {
            return false;
        }
        this.browserPresenter.release();
        this.clientFiles.failAll("the session was released");
        LOG.debug("Session released: {}", RemoteAppSecurity.logName(this.id));
        return true;
    }

    /**
     * Marks the session let go of if no socket holds it — in one step with the attach of a socket
     * ({@link #setWsSession}), so a reconnection attaching it at that moment either keeps it or finds it gone, never
     * attaches to a session being torn down.
     *
     * @return whether it was idle, and is now let go of: the caller releases it
     */
    public boolean claimIfIdle() {
        synchronized (this.wsSessionLock) {
            // a socket that closed with no notice yet holds the session no more than none
            if ((this.wsSession != null && this.wsSession.isOpen()) || this.released) {
                return false;
            }
            this.released = true;
            return true;
        }
    }

    /** Whether the session was let go of: a message must not reach it. */
    public boolean isReleased() {
        synchronized (this.wsSessionLock) {
            return this.released;
        }
    }

    // :: Instance ID generation

    public int nextInstanceId() {
        return this.instanceIdGen++;
    }

    // :: WebSocket session

    /** The connection the session writes to; {@code null} when none is attached. */
    public WebSocketConnection getWsSession() {
        return wsSession;
    }

    /**
     * The connection {@code connection} is the session's from now on, with the key its handshake agreed: what the
     * session writes goes to it.
     */
    public void attach(WebSocketConnection connection, byte[] key) {
        this.dataSecurity.useKey(key);
        this.setWsSession(connection);
    }

    /** Whether {@code connection} is the session's. */
    public boolean isAttachedTo(WebSocketConnection connection) {
        synchronized (this.wsSessionLock) {
            return this.wsSession == connection;
        }
    }

    /**
     * A connection whose handshake found no session was just attached: when the session's first answer was drawn
     * already, to no connection (it was made from another connection's message), every view goes whole on this one,
     * with the address, as after a handshake on a started session.
     */
    public void drawWholeOnAttach() {
        this.messageLock.lock();
        try {
            if (this.creationAnswered) {
                this.resetForReconnect();
            }
        } finally {
            this.messageLock.unlock();
        }
    }

    void setWsSession(WebSocketConnection wsSession) {
        this.attachIfLive(wsSession);
    }

    /**
     * Makes {@code wsSession} the session's connection, in one step with the check that the session was not let go of.
     *
     * @return {@code false} when it was: the socket finds it gone, and the session is made anew
     */
    private boolean attachIfLive(WebSocketConnection wsSession) {
        boolean attached;
        synchronized (this.wsSessionLock) {
            if (this.released && wsSession != null) {
                return false;
            }
            attached = wsSession != null && this.wsSession != wsSession;
            this.wsSession = wsSession;
            var ip = wsSession != null ? wsSession.clientIp() : null;
            if (ip != null) {
                this.clientAddress = ip;
            }
        }
        // a file a read was waiting for came on the connection replaced: it will not come
        if (attached) {
            this.clientFiles.failAll("the connection was replaced");
        }
        // Views dirtied while there was no socket (the browser's, as the application is born) go out now
        if (attached && !this.dirtyViewMap.isEmpty()) {
            host.getRegistry().enqueueDirty(this.getOwnerAsRemoteApp());
        }
        return true;
    }

    /**
     * Lets go of {@code connection}, if it is still the one attached. A connection that closes after a newer one took
     * its place — the client reconnected before the old one's close came — leaves the newer one attached.
     *
     * @return whether it was attached, and now none is
     */
    public boolean detach(WebSocketConnection connection) {
        synchronized (this.wsSessionLock) {
            if (this.wsSession == null || !this.wsSession.id().equals(connection.id())) {
                return false;
            }
            this.wsSession = null;
        }
        this.clientFiles.failAll("the connection ended");
        return true;
    }

    /**
     * The client's address: of the socket attached, or of the last one after it closed, so an action that ends after its
     * page went away still knows whom it ran for; {@code null} while no socket that knew it was ever attached. What an
     * action counts per address (the sign-in's limit) is given this one.
     */
    public String getClientAddress() {
        return this.clientAddress;
    }

    /** {@link #getClientAddress}, or {@code 127.0.0.1} when there is none: for the log. */
    public String getClientIp() {
        var address = this.clientAddress;
        return address != null ? address : "127.0.0.1";
    }

    // :: Data security

    public RemoteDataSecurity getDataSecurity() {
        return dataSecurity;
    }

    // :: Client storage

    public RemoteClientStorage getClientStorage() {
        return clientStorage;
    }

    // :: Browser presenter

    public RemoteBrowserPresenter getBrowserPresenter() {
        return this.browserPresenter;
    }

    // :: View management

    public RemoteViewImpl getViewInstanceById(String vsid) {
        return this.viewMap.get(vsid);
    }

    public Map<String, RemoteViewImpl> getViewMap() {
        return viewMap;
    }

    /** The view that draws the scope for the client, made the first time a scope that holds it is written. */
    public RemoteViewImpl viewOf(Scope scope) {
        synchronized (this.scopeViewMap) {
            var view = this.scopeViewMap.get(scope);
            if (view == null) {
                this.requireOwnClassId(scope.getClass());
                view = RemoteViewImpl.forScope(this.getOwnerAsRemoteApp(), scope);
                this.scopeViewMap.put(scope, view);
            }
            return view;
        }
    }

    /**
     * Refuses a scope class whose {@code CLASS_ID} another one drew under, the browser's included: the client draws a
     * view by the component registered under its id, so it would draw this one with the other's.
     */
    private void requireOwnClassId(Class<?> scopeClass) {
        var classId = RemoteViewImpl.classIdOf(scopeClass);
        var first = this.classOfId.putIfAbsent(classId, scopeClass.getName());
        if (first != null && !first.equals(scopeClass.getName())) {
            throw new IllegalStateException(scopeClass.getName() + " declares the CLASS_ID " + classId + " of " + first
                    + ": each scope needs its own");
        }
    }

    /** The view no longer draws its scope. */
    public void forgetView(RemoteViewImpl view) {
        this.scopeViewMap.remove(view.scope(), view);
    }

    public void putView(RemoteViewImpl view) {
        this.viewMap.put(view.instanceId(), view);
    }

    public void removeView(String instanceId) {
        this.dirtyViewMap.remove(instanceId);
        var removed = this.viewMap.remove(instanceId);
        if (removed != null) {
            this.releasedViews.add(instanceId);
        }
    }

    /** A value of the client's storage was set or removed: it goes to the client as a changed view goes. */
    private void storageChanged() {
        var registry = host.getRegistry();
        if (registry == null) {
            return;
        }
        registry.enqueueDirty(this.getOwnerAsRemoteApp());
        if (this.processingSubmit) {
            registry.flushSoon(this.getOwnerAsRemoteApp());
        }
    }

    public void markDirty(RemoteViewImpl view) {
        this.dirtyViewMap.put(view.instanceId(), view);
        host.getRegistry().enqueueDirty(this.getOwnerAsRemoteApp());
        if (this.processingSubmit) {
            host.getRegistry().flushSoon(this.getOwnerAsRemoteApp());
        }
    }

    /** Every view goes again, whole: the client may have lost what it had, or be out of step. */
    public void updateAllViews() {
        this.viewMap.forEach((_ignored, v) -> v.redraw());
    }

    /**
     * A connection attached again: every view is drawn again, and the first write carries every live view, so the client
     * lets go of the ones released while it was away — or whose release went to a connection that was already dead.
     */
    public void resetForReconnect() {
        this.lastSentFragment = null;
        this.releasedViews.clear();
        this.activeViewsDue = true;
        this.updateAllViews();
    }

    // :: History

    /**
     * The address changed: it is read and signed now, and the next message carries it. The application calls this in the
     * turn of the actions — at the end of an action, and of a navigation's commit or rollback —, since reading it runs
     * each presenter's {@code publishParameters}, the presenters' code, which never runs beside an action; a write only
     * takes what was read. An address that cannot be read is logged, and the one before stays. The mark that the
     * address replaces the history entry ({@link br.com.wdc.framework.cube.CubeApplication#replaceHistoryEntry}) is
     * this publication's, taken first: a read that fails does not leave it to the next.
     */
    public void updateHistory() {
        var cubeApp = host.getCubeApp();
        var replacing = cubeApp.takeHistoryReplacement();
        String address;
        try {
            var intent = cubeApp.newIntent();
            if (intent.getPlace() == null) {
                intent.setPlace(cubeApp.getRootPlace());
            }
            intent.setParameter("sign", security.signAddress(intent.toString()));
            address = intent.toString();
        } catch (RuntimeException failed) {
            LOG.error("Session {}: the address could not be read", RemoteAppSecurity.logName(this.id), failed);
            return;
        }
        this.address = address;
        // one writer: the turn of the actions
        var publication = this.publications + 1;
        if (replacing != null) {
            this.replacing = new Replacing(publication, replacing);
        }
        this.publications = publication;
    }

    /** The address was published, or changed, since the last message that carried it. */
    private boolean addressDue() {
        var fragment = this.address;
        return fragment != null && (this.publications != this.sentPublications || !fragment.equals(this.lastSentFragment));
    }

    // :: Navigation

    public void safeGo(String path) {
        var intent = CubeIntent.parse(path);
        var actualSignature = intent.removeParameter("sign");
        var signed = security.verifyAddress(intent.toString(),
                actualSignature == null ? null : String.valueOf(actualSignature));
        var asked = intent;
        // in the turn: the address the application is at is read from its presenters
        this.exclusively(() -> {
            var target = asked;
            if (!signed) {
                this.updateHistory();
                var cubeApp = host.getCubeApp();
                target = cubeApp.newIntent();
                if (target.getPlace() == null) {
                    target.setPlace(cubeApp.getRootPlace());
                }
            }
            host.performGo(target);
        });
    }

    /**
     * Runs {@code task} as an action of the session, after the one in progress ({@link #exclusively}). What it changes
     * goes to the client at the next flush (the views it dirties are queued).
     */
    public void runAsAction(Runnable task) {
        this.exclusively(task);
    }

    /**
     * Runs {@code body} one at a time with the application's actions ({@link CubeApplication#runAction}, which a
     * request's events take through their guard). A flush meanwhile sends what it changed so far; only the presenters'
     * computed state waits for the turn ({@link #inTheTurnIfFree}).
     */
    private void exclusively(Runnable body) {
        host.getCubeApp()
                .runAction(body);
    }

    // :: Error handling

    /**
     * The host's alert for an unexpected error (alert {@code -1}, with the cause's message): the client words it in its
     * user's language.
     */
    public void alertUnexpectedError(Log logger, String message, Throwable e) {
        this.browserPresenter.alertUnexpectedError(logger, message, e);
    }

    // :: Request processing

    /**
     * Carries out a request and answers it: the form data, then the events, then what changed. A request runs once: one
     * whose id is not above the last one run (the client sends anew, on a new socket, what it saw no answer to) is not
     * read again.
     */
    public void sendResponse(Map<String, Object> request) throws Exception {
        this.messageLock.lock();
        try {
            this.answer(request);
        } finally {
            this.messageLock.unlock();
        }
    }

    private void answer(Map<String, Object> request) throws Exception {
        this.startIfDue();
        var incomingRequestId = RemoteProtocol.requestIdOf(request.get("requestId"));
        if (incomingRequestId == null) {
            LOG.debug("Discarding request: no valid requestId");
            return;
        }
        long last;
        do {
            last = this.lastRequestId.get();
            if (incomingRequestId <= last) {
                LOG.debug("Discarding request: incoming={} <= last={}", incomingRequestId, last);
                return;
            }
        } while (!this.lastRequestId.compareAndSet(last, incomingRequestId));

        try {
            this.processingSubmit = true;
            // The action starts once no write is under way, and from then on a write (the immediate flush, showing the
            // action's progress) leaves the computed state alone: the navigation may be halfway
            this.writeLock.lock();
            try {
                this.dispatching = true;
            } finally {
                this.writeLock.unlock();
            }
            try {
                this.runDispatchPhase(request);
            } finally {
                this.dispatching = false;
                this.lastRunRequestId.accumulateAndGet(incomingRequestId, Math::max);
            }
            this.drainAndSend(incomingRequestId);
        } catch (Exception e) {
            throw new ResponseNotSent(e);
        } finally {
            this.processingSubmit = false;
        }
    }

    /**
     * Answers the message the session was made from. The session was made from its address, so its events are not
     * carried out — they were aimed at views of a session that no longer exists — but it is answered, with its id, as
     * a request carried out: the client does not wait for it, nor send it again.
     *
     * @param pageHadViews whether the page is not new ({@code newPage: false} in its handshake): it still holds the views
     *            of the session this one takes the place of, and the answer lists, after the scopes, every view this one
     *            has. Listed before the start, the views would be the browser's alone — view ids repeat between sessions
     *            — and the client would let go of the ones this session is about to send again
     */
    public void sendCreationResponse(Map<String, Object> request, boolean pageHadViews) {
        this.messageLock.lock();
        try {
            this.answerCreation(request, pageHadViews);
        } finally {
            this.messageLock.unlock();
        }
    }

    private void answerCreation(Map<String, Object> request, boolean pageHadViews) {
        this.startIfDue();
        this.creationAnswered = true;
        var requestId = RemoteProtocol.requestIdOf(request.get("requestId"));
        if (requestId != null) {
            this.lastRequestId.accumulateAndGet(requestId, Math::max);
            this.lastRunRequestId.accumulateAndGet(requestId, Math::max);
        }
        if (pageHadViews) {
            this.activeViewsDue = true;
        }
        this.drainAndSend(requestId != null ? requestId : this.lastRunRequestId.get());
    }

    /**
     * Sets up a session being made from {@code request}: the connection's key, what the client keeps ({@code storage})
     * and the address it is at — the browser's start ({@code p.path}), or else its handshake's {@code path}, or else the
     * application's own. It navigates there with its first answer, not while it is made: an address the host did not
     * sign goes to the root.
     */
    public void start(Map<String, Object> request) {
        this.messageLock.lock();
        try {
            this.startFrom(request);
        } finally {
            this.messageLock.unlock();
        }
    }

    private void startFrom(Map<String, Object> request) {
        // nothing goes before the answer to the message the session is made from (sendCreationResponse)
        this.creationAnswerDue = true;
        this.dataSecurity.useKey((byte[]) request.get(RemoteDataSecurity.CHANNEL_KEY));
        this.clientStorage.loadFromBootstrap(request.get("storage"));
        this.takeLocale(request);

        var path = this.address;
        if (request.get(HANDSHAKE_PATH) instanceof String handshakePath && !handshakePath.isBlank()) {
            path = handshakePath;
        }
        if (request.get(RemoteBrowserPresenter.BROWSER_VSID) instanceof Map<?, ?> form
                && form.get("p.path") instanceof String startPath && !startPath.isBlank()) {
            path = startPath;
        }
        this.startPath = path;
        this.startDue = true;
    }

    /**
     * Runs the session's first navigation, once, before the first answer. A navigation that fails releases the session.
     *
     * @throws SessionNotStarted when it failed: the socket closes, and the client makes the session again
     */
    private void startIfDue() {
        if (!this.startDue) {
            return;
        }
        this.startDue = false;
        var path = this.startPath;
        this.startPath = null;
        try {
            this.safeGo(path);
        } catch (RuntimeException | Error caught) {
            if (this.host.getCubeApp() instanceof RemoteApplication app) {
                try {
                    app.release();
                } catch (RuntimeException | Error releaseFailed) {
                    caught.addSuppressed(releaseFailed);
                }
            }
            throw new SessionNotStarted(caught);
        }
    }

    /**
     * A handshake on a session that already started: {@code connection} is its connection from now on, with the key
     * it agreed. The answer carries the host's key and version, the last request run — or {@code -1} to a new page,
     * which counts its requests from the start —, the address and every view, changed or not: what was sent to the
     * socket before may never have arrived. What changed in the client's storage waits for the next message: the
     * client deciphers it with the key this answer gives.
     *
     * @return {@code null} when the session was let go of meanwhile: nothing is attached, and the handshake is answered
     *         as one with no session yet
     */
    public HandshakeAnswer acceptHandshake(WebSocketConnection connection, byte[] key, String serverKey,
            Map<String, Object> request) {
        return this.acceptHandshake(connection, key, serverKey, request, () -> true);
    }

    /**
     * {@link #acceptHandshake(WebSocketConnection, byte[], String, Map)}, taken only while {@code stillCurrent} holds
     * once the session's locks are held: a connection a newer one replaced meanwhile puts neither its key nor its
     * socket in place of the newer one's, and its answer sends nothing ({@link HandshakeAnswer#superseded()}). The caller
     * holds no lock of its own while it waits: a write of the session, failing on a closed socket, closes that socket on
     * the writing thread, and the close takes the caller's lock.
     */
    public HandshakeAnswer acceptHandshake(WebSocketConnection connection, byte[] key, String serverKey,
            Map<String, Object> request, BooleanSupplier stillCurrent) {
        // held until the answer is sent: no message, and no flush, reaches the connection before it
        this.messageLock.lock();
        this.writeLock.lock();
        try {
            if (!stillCurrent.getAsBoolean()) {
                this.writeLock.unlock();
                this.messageLock.unlock();
                return new HandshakeAnswer();
            }
            long answered;
            if (RemoteProtocol.isNewPage(request)) {
                this.lastRequestId.set(RemoteProtocol.NEW_PAGE);
                this.lastRunRequestId.set(RemoteProtocol.NEW_PAGE);
                answered = RemoteProtocol.NEW_PAGE;
            } else {
                var seen = RemoteProtocol.answeredIdOf(request);
                this.lastRequestId.accumulateAndGet(seen, Math::max);
                answered = this.lastRunRequestId.accumulateAndGet(seen, Math::max);
            }
            this.dataSecurity.useKey(key);
            if (!this.attachIfLive(connection)) {
                // let go of meanwhile: the handshake is answered as one with no session yet
                this.writeLock.unlock();
                this.messageLock.unlock();
                return null;
            }
            this.resetForReconnect();
            return new HandshakeAnswer(answered, serverKey);
        } catch (RuntimeException | Error failed) {
            this.writeLock.unlock();
            this.messageLock.unlock();
            throw failed;
        }
    }

    /**
     * The answer to a handshake {@link #acceptHandshake} took: it holds the session's message and write locks until it
     * is sent, on the same thread, once the dispatcher let go of its connection's lock — a takeover or a close of the
     * connection does not wait for the answer.
     */
    public final class HandshakeAnswer {

        private final long answered;
        private final String serverKey;
        private final boolean superseded;

        private HandshakeAnswer(long answered, String serverKey) {
            this.answered = answered;
            this.serverKey = serverKey;
            this.superseded = false;
        }

        /** The answer to a connection replaced before its handshake was taken: it holds no lock, and sends nothing. */
        private HandshakeAnswer() {
            this.answered = 0;
            this.serverKey = null;
            this.superseded = true;
        }

        /** Whether a newer connection replaced this one before its handshake was taken. */
        public boolean superseded() {
            return this.superseded;
        }

        public void send() {
            if (this.superseded) {
                return;
            }
            var support = RemoteApplicationSupport.this;
            try {
                support.inTheTurnIfFree(computed -> support.write(this.answered, this.serverKey, computed));
            } finally {
                support.writeLock.unlock();
                support.messageLock.unlock();
            }
        }
    }

    // :: Flush (called by registry)

    /**
     * Sends what changed outside a request. Runs on the registry's flush thread, which serves every session: a session
     * busy now — a navigation holds it, or a request is writing to its socket — is not waited for.
     *
     * @return {@code false} when the session was busy and nothing was flushed
     */
    public boolean flushDirtyViews() {
        this.dirtyQueued.set(false);

        // a session being made has no screen to show before the answer that makes it: that answer takes what is due
        if (this.creationAnswerDue) {
            return true;
        }

        if ((this.dirtyViewMap.isEmpty() && this.releasedViews.isEmpty() && !this.settleDue() && !this.computedDue
                && !this.clientStorage.hasChanges() && !this.clientFiles.hasRequestsDue()) || this.wsSession == null) {
            return true;
        }

        // a navigation halfway shows a screen half built, or one its failure will undo — one a message runs, or one run
        // off the turn of the messages: the flush waits for it to end, and the screen then goes with the address
        var cubeApp = host.getCubeApp();
        if (cubeApp != null && cubeApp.isNavigating()) {
            return false;
        }
        try {
            if (this.messageLock.tryLock()) {
                try {
                    this.drainAndSend(null);
                } finally {
                    this.messageLock.unlock();
                }
            } else if (this.dispatching && this.writeLock.tryLock()) {
                try {
                    // the events may have ended meanwhile: then their answer, waiting for this write, takes what is left
                    if (this.dispatching) {
                        this.drainAndSend(null);
                    }
                } finally {
                    this.writeLock.unlock();
                }
            } else {
                // a handshake, the start, or an answer being written: the next flush
                return false;
            }
        } catch (Exception e) {
            if (RemoteDispatcher.isDisconnection(e)) {
                // the socket closed meanwhile: what was not sent goes again on the next connection
                LOG.debug("Background flush of session {}: the connection is gone", RemoteAppSecurity.logName(this.id));
            } else {
                LOG.error("Error during background flush", e);
            }
        }
        // Re-enqueue if views became dirty during flush
        if (!this.dirtyViewMap.isEmpty()) {
            host.getRegistry().enqueueDirty(this.getOwnerAsRemoteApp());
        }
        return true;
    }

    // :: The client's files

    /**
     * Asks the client for a file the user chose, in the next message, and answers the call that waits for it: the
     * application's {@code requestClientFile} hands its requests here.
     */
    public ThrowingSupplier<byte[]> requestClientFile(ChosenFile file, long limit, boolean head) {
        return this.clientFiles.request(file, limit, head);
    }

    /** A binary frame of the client's: a piece of a file asked for ({@link RemoteClientFiles}). */
    public void receiveFile(ByteBuffer frame) {
        this.clientFiles.receive(frame);
    }

    // :: Downloads

    /** The address, relative to the session's, of a download a scope offers ({@link RemoteDownloads}). */
    public String downloadUrlOf(Download download) {
        return this.downloads.urlOf(download, System.currentTimeMillis() / 1000);
    }

    /** The download an address of this session's names, while it has not expired. */
    public Optional<Download> findDownload(String downloadId, String expiresAt, String signature) {
        return this.downloads.find(downloadId, expiresAt, signature, System.currentTimeMillis() / 1000);
    }

    /** The download was fetched: what waits for it ({@link br.com.wdc.framework.cube.DownloadProp}) runs, as an action. */
    public void downloadFetched(Download download) {
        this.runAsAction(download::fetched);
    }

    // :: Deliveries

    /**
     * Every load the application started off the turn has been answered: when the client was told more is coming, the
     * next flush tells it nothing is, even with no view changed.
     */
    public void deliveriesSettled() {
        if (this.pendingAnnounced) {
            host.getRegistry().enqueueDirty(this.getOwnerAsRemoteApp());
        }
    }

    /** The client was told more is coming, and nothing is any more. */
    private boolean settleDue() {
        return this.pendingAnnounced && this.deliveriesPending() == 0;
    }

    private int deliveriesPending() {
        var cubeApp = host.getCubeApp();
        return cubeApp != null ? cubeApp.deliveriesPending() : 0;
    }

    // :: Registry coordination

    public AtomicBoolean dirtyQueued() {
        return this.dirtyQueued;
    }

    public long getLastWakeupNanos() {
        return this.lastWakeupNanos;
    }

    public void setLastWakeupNanos(long nanos) {
        this.lastWakeupNanos = nanos;
    }

    public boolean isProcessingSubmit() {
        return this.processingSubmit;
    }

    // :: Private methods

    private RemoteApplication getOwnerAsRemoteApp() {
        // The host's CubeApp implements RemoteApplication
        return (RemoteApplication) host.getCubeApp();
    }

    /**
     * Takes the dirty views and writes them, with the request's id when it answers one; one writer at a time. With no
     * connection attached nothing is taken: the dirty views and the storage's changes wait for the next one.
     */
    private void drainAndSend(Long requestId) {
        this.writeLock.lock();
        try {
            if (this.wsSession == null) {
                return;
            }
            this.inTheTurnIfFree(computed -> this.write(requestId, null, computed));
        } finally {
            if (requestId != null) {
                // an answer went, or none can (no connection): a flush may go after it
                this.creationAnswerDue = false;
            }
            this.writeLock.unlock();
        }
    }

    /** A write of the host's, told whether it runs in the turn of the actions ({@link #inTheTurnIfFree}). */
    @FunctionalInterface
    private interface Write {

        /** @return whether no computed state is owed after it: it computed it, or wrote no screen to compute it for */
        boolean run(boolean computed);
    }

    /**
     * Runs {@code write} in a turn of the actions when the turn is free, with the presenters' computed state, which is
     * their code and never runs beside an action. The write does not wait for the turn: when an action holds it (a
     * load's answer, an action of the host's), it goes at once without the computed state, and a write after the
     * action computes it ({@link #computedDue}). While a request's events are being carried out it goes without it too:
     * a navigation halfway has no root presenter yet, and the request's own answer computes it once they are done.
     */
    private void inTheTurnIfFree(Write write) {
        var cubeApp = host.getCubeApp();
        if (cubeApp == null) {
            write.run(true);
            return;
        }
        if (this.dispatching) {
            write.run(false);
            return;
        }
        if (cubeApp.tryRunAction(() -> {
            if (write.run(true)) {
                this.computedDue = false;
            }
        })) {
            return;
        }
        this.computedDue = true;
        this.enqueueFlush();
        write.run(false);
    }

    /**
     * Writes a message: the answer to {@code requestId} (with the host's key after a handshake, {@code serverKey}), or,
     * with neither, what changed outside a request. While a navigation is under way (one an action outside this request
     * runs), it carries no screen — no views, no views released, no live views, no address —: they wait for the flush
     * after it. A message built while a navigation started does not go; an answer then goes again without the screen.
     */
    private boolean write(Long requestId, String serverKey, boolean computed) {
        var cubeApp = host.getCubeApp();
        // read before the screen is checked: a navigation that starts from here on is seen when the message is built
        var navigations = cubeApp != null ? cubeApp.navigationsStarted() : 0L;
        var screen = cubeApp == null || !cubeApp.isNavigating();
        if (!screen) {
            this.enqueueFlush();
        } else if (computed) {
            this.commitComputedState();
        }
        var dirtyViews = screen ? this.drainDirtyViews() : List.<RemoteViewImpl>of();
        var answer = requestId != null || serverKey != null;
        if (!answer && dirtyViews.isEmpty() && (!screen || this.releasedViews.isEmpty() && !this.addressDue())
                && !this.settleDue() && !this.clientStorage.hasChanges() && !this.clientFiles.hasRequestsDue()) {
            // outside a request, only what changed goes: views, the address, the client's storage, the files asked
            // for, or that nothing more is coming
            return screen;
        }
        if (this.writeAndSendResponse(requestId, serverKey, dirtyViews, screen ? navigations : -1L)) {
            return screen;
        }
        if (answer) {
            this.writeAndSendResponse(requestId, serverKey, List.of(), -1L);
        }
        return false;
    }

    /** Asks the registry for a flush. */
    private void enqueueFlush() {
        var registry = host.getRegistry();
        if (registry != null) {
            registry.enqueueDirty(this.getOwnerAsRemoteApp());
        }
    }

    /**
     * The presenters' computed state, and the browser's content, in the turn ({@link #inTheTurnIfFree}, which never
     * runs it while a request's events run), before the dirty views are taken, so that what it changes goes in the
     * same write.
     */
    private void commitComputedState() {
        var cubeApp = host.getCubeApp();
        if (cubeApp != null) {
            cubeApp.commitComputedState();
        }
        this.browserPresenter.commitComputedState();
    }

    private List<RemoteViewImpl> drainDirtyViews() {
        var snapshot = new java.util.ArrayList<RemoteViewImpl>(this.dirtyViewMap.size());
        var it = this.dirtyViewMap.values().iterator();
        while (it.hasNext()) {
            snapshot.add(it.next());
            it.remove();
        }
        return snapshot;
    }

    /**
     * Writes to the attached connection. With none — it closed between the check and the write — nothing goes out:
     * the next connection's handshake draws every view again ({@link #resetForReconnect}).
     */
    private void sendTextToClient(String text) {
        var socket = this.wsSession;
        if (socket == null) {
            LOG.debug("No connection to write to for session {}", RemoteAppSecurity.logName(this.id));
            return;
        }
        socket.sendText(text);
    }

    // :: Dispatch Phase

    private void runDispatchPhase(Map<String, Object> request) throws Exception {
        this.takeLocale(request);
        var refused = this.syncScopes(request);

        @SuppressWarnings("unchecked")
        var eventList = (List<String>) request.get("event");
        if (eventList == null || eventList.isEmpty()) {
            return;
        }

        var viewNotFound = new MutableBoolean(false);
        for (var eventEntry : this.computeEventMap(eventList).entrySet()) {
            // the events of a view whose form was refused do not run: they would act on what the user did not send
            if (!refused.contains(viewIdOf(eventEntry.getKey()))) {
                submitEvent(request, viewNotFound, eventEntry, eventEntry.getKey());
            }
        }

        if (viewNotFound.isTrue()) {
            this.updateAllViews();
        }
    }

    /**
     * The language and time zone the message tells ({@code "locale": {"language", "timeZone"}}), given to the
     * application before anything else in it runs; a value that is no text is not told.
     */
    private void takeLocale(Map<String, Object> request) {
        if (request.get("locale") instanceof Map<?, ?> locale) {
            var language = locale.get("language") instanceof String text ? text : null;
            var timeZone = locale.get("timeZone") instanceof String text ? text : null;
            if (language != null || timeZone != null) {
                host.getCubeApp()
                        .setClientLocale(new ClientLocale(language, timeZone));
            }
        }
    }

    private void submitEvent(Map<String, Object> request, MutableBoolean viewNotFound,
            Entry<String, Integer> eventEntry, String rawEvent) throws Exception {
        // <view-id>:<instance-id>:<event-code>; an item out of that shape is the client's mistake: it is skipped
        var pos = rawEvent.lastIndexOf(':');
        if (pos != -1) {
            var viewId = rawEvent.substring(0, pos);
            var view = this.viewMap.get(viewId);
            Integer eventCode = eventCodeOf(rawEvent.substring(pos + 1));
            var rawForm = request.get(viewId);
            if (eventCode == null || rawForm != null && !(rawForm instanceof Map)) {
                LOG.debug("Skipping a malformed event: {}", rawEvent);
                return;
            }
            if (view != null) {
                try {
                    @SuppressWarnings("unchecked")
                    var formData = rawForm == null ? Collections.<String, Object>emptyMap() : (Map<String, Object>) rawForm;

                    view.submit(eventCode, eventEntry.getValue(), formData);
                } catch (ClientInputException e) {
                    // the client sent what the view cannot take: discarded, the view drawn again as it is
                    LOG.warn("Discarded an event of session {}: {}", RemoteAppSecurity.logName(this.getId()),
                            e.getMessage());
                    view.redraw();
                } catch (@SuppressWarnings("java:S1181") Throwable e) {
                    // through the application, which may show it its own way
                    this.owner.alertUnexpectedError(LOG, "During the event " + rawEvent, e);
                    view.redraw();
                }
            } else {
                viewNotFound.setTrue();
            }
        }
    }

    /** The view an event item names ({@code <view-id>:<event-code>}); the item itself when it has no code. */
    private static String viewIdOf(String rawEvent) {
        var pos = rawEvent.lastIndexOf(':');
        return pos == -1 ? rawEvent : rawEvent.substring(0, pos);
    }

    private static Integer eventCodeOf(String text) {
        try {
            return Integer.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Hands each view its form data. A view that cannot take what the client sent is skipped, as a malformed event is,
     * and so are its events; one whose presenter fails is shown as a failing event is, and its events do not run
     * either: they would act on a form taken only in part. Either way the others are synced and the request goes on:
     * their events run and it is answered.
     *
     * @return the views whose form data was refused
     */
    private Set<String> syncScopes(Map<String, Object> request) {
        // a message with no form data (the keep-alive) syncs nothing, and does not wait for the turn of the actions
        if (request.entrySet()
                .stream()
                .noneMatch(entry -> entry.getValue() instanceof Map && this.viewMap.containsKey(entry.getKey()))) {
            return Set.of();
        }
        var refused = new HashSet<String>();
        this.exclusively(() -> {
            for (final Map.Entry<String, Object> entry : request.entrySet()) {
                var view = this.viewMap.get(entry.getKey());
                // a view's formData is an object; anything else is skipped
                if (view != null && entry.getValue() instanceof Map) {
                    @SuppressWarnings("unchecked")
                    var formData = (Map<String, Object>) entry.getValue();
                    try {
                        view.syncClientToServer(formData);
                    } catch (ClientInputException e) {
                        LOG.warn("Discarded the form data of a view of session {}: {}",
                                RemoteAppSecurity.logName(this.getId()), e.getMessage());
                        refused.add(entry.getKey());
                        view.redraw();
                    } catch (@SuppressWarnings("java:S1181") Throwable e) {
                        this.owner.alertUnexpectedError(LOG, "During the form data of " + entry.getKey(), e);
                        refused.add(entry.getKey());
                        view.redraw();
                    }
                }
            }
        });
        return refused;
    }

    /** How many times each event comes in the message, in the order the user fired them. */
    private Map<String, Integer> computeEventMap(List<String> eventList) {
        var eventMap = LinkedHashMap.<String, Integer>newLinkedHashMap(eventList.size());
        eventList.forEach(eventId -> {
            final Integer qtde = eventMap.get(eventId);
            if (qtde == null) {
                eventMap.put(eventId, 1);
            } else {
                eventMap.put(eventId, qtde + 1);
            }
        });
        return eventMap;
    }

    // :: Response Phase

    /**
     * Writes a message and sends it. Writing it takes, as given to the client, the address, the storage's changes, the
     * file requests, the views released, the live views and the views' scopes. A message that does not go out gives
     * back only what it took: the next one carries it, each view it took whole, and a later change of the same storage
     * key wins over it.
     *
     * @param navigations the navigations started when the screen was checked; {@code -1} for a message without the
     *            screen. A navigation started since, or under way, keeps the message from going: it would show a screen
     *            half built, or one its failure will undo. Then everything it held is owed again, as after a failure
     * @return whether the message went
     */
    boolean writeAndSendResponse(Long requestId, String serverKey, List<RemoteViewImpl> dirtyViews, long navigations) {
        var screen = navigations >= 0;
        var cubeApp = host.getCubeApp();
        // read before the address: a publication made from here on goes in the next message
        var published = this.publications;

        // not in a handshake's answer, which gives the client the key it needs to read them: they go in the next one
        var storageDelta = serverKey == null ? this.clientStorage.takeChanges() : null;
        // nor the file requests: the client answers them only once it holds the key
        var fileRequests = serverKey == null ? this.clientFiles.takeRequests() : null;
        var pendingAnnouncedBefore = this.pendingAnnounced;
        var taken = new Taken(this.lastSentFragment, this.sentPublications, this.activeViewsDue, dirtyViews);
        try {
            var strWriter = new StringWriter();
            var json = new JsonExtensibleObjectOutput(new JsonWriter(strWriter));
            try {
                this.writeResponseJson(json, requestId, serverKey, dirtyViews, storageDelta, fileRequests, screen,
                        published, taken);
            } finally {
                json.flush();
            }

            if (screen && cubeApp != null && (cubeApp.isNavigating() || cubeApp.navigationsStarted() != navigations)) {
                this.pendingAnnounced = pendingAnnouncedBefore;
                if (storageDelta != null) {
                    this.clientStorage.putBack(storageDelta);
                }
                if (fileRequests != null) {
                    fileRequests.putBack();
                }
                this.giveBack(taken);
                this.enqueueFlush();
                return false;
            }

            var jsonResponse = strWriter.toString();
            if (jsonResponse.length() > 2) {
                this.sendTextToClient(jsonResponse);
            }
        } catch (RuntimeException | Error e) {
            this.pendingAnnounced = pendingAnnouncedBefore;
            if (storageDelta != null) {
                this.clientStorage.putBack(storageDelta);
            }
            if (fileRequests != null) {
                fileRequests.putBack();
            }
            this.giveBack(taken);
            throw e;
        }
        return true;
    }

    private void writeResponseJson(ExtensibleObjectOutput json, Long requestId, String serverKey,
            List<RemoteViewImpl> dirtyViews, Map<String, Map<String, String>> storageDelta,
            RemoteClientFiles.Requests fileRequests, boolean screen, long published, Taken taken) {
        json.beginObject();
        {
            // the request it answers; outside one, the last request run, so the client knows what came of its queue
            json.name("requestId").value(requestId != null ? requestId : this.lastRunRequestId.get());
            if (serverKey != null) {
                json.name("serverKey").value(serverKey);
                json.name("protocol").value(RemoteProtocol.VERSION);
            }

            // Client storage deltas
            if (storageDelta != null) {
                json.name("storage");
                json.beginObject();
                for (var scopeEntry : storageDelta.entrySet()) {
                    json.name(scopeEntry.getKey());
                    json.beginObject();
                    for (var kv : scopeEntry.getValue().entrySet()) {
                        json.name(kv.getKey());
                        var wireValue = this.clientStorage.wireValue(kv.getValue());
                        if (wireValue == null) {
                            json.nullValue();
                        } else {
                            json.value(wireValue);
                        }
                    }
                    json.endObject();
                }
                json.endObject();
            }

            // the address the application published: a write never reads it from the presenters
            var currentFragment = screen ? this.address : null;
            if (currentFragment != null
                    && (published != this.sentPublications || !currentFragment.equals(this.lastSentFragment))) {
                this.lastSentFragment = currentFragment;
                var replacing = this.replacing;
                var replaces = replacing != null && replacing.publication() > this.sentPublications
                        && replacing.publication() <= published;
                this.sentPublications = published;
                json.name("uri").value(currentFragment);
                if (replaces) {
                    json.name("uriReplace").value(true);
                    var under = replacing.how()
                            .placesUnder();
                    if (!under.isEmpty()) {
                        json.name("uriReplaceUnder").beginArray();
                        for (var name : under.stream()
                                .sorted()
                                .toList()) {
                            json.value(name);
                        }
                        json.endArray();
                    }
                }
            }

            // the files the application reads, each asked once
            if (fileRequests != null) {
                this.clientFiles.writeRequests(json, fileRequests);
            }

            // Loads still on their way (the screen's Delivery calls): more is coming, then the message that says not
            if (this.deliveriesPending() > 0) {
                json.name("pending").value(true);
                this.pendingAnnounced = true;
                // the last one answered between the count read and the mark: nobody else will ask for the flush
                if (this.deliveriesPending() == 0) {
                    host.getRegistry().enqueueDirty(this.getOwnerAsRemoteApp());
                }
            } else if (this.pendingAnnounced) {
                json.name("pending").value(false);
                this.pendingAnnounced = false;
            }

            if (!dirtyViews.isEmpty()) {
                json.name("scopes");
                json.beginArray();

                var queue = new java.util.ArrayDeque<RemoteViewImpl>(dirtyViews);
                var written = new java.util.HashSet<String>();
                while (!queue.isEmpty()) {
                    var view = queue.poll();
                    if (view.isReleased() || !written.add(view.instanceId())) {
                        continue;
                    }
                    taken.written.add(view);
                    view.writeScope(json);

                    // Views born while writing (a segment or a row drawn for the first time) go in this same
                    // response: the scope just written already refers to them. A view already written here and
                    // marked dirty again meanwhile stays queued for the next message, on purpose: an action may be
                    // running beside a background flush, and what it changed after the view was written must still
                    // reach the client
                    if (queue.isEmpty()) {
                        for (var born : this.dirtyViewMap.values()) {
                            if (!written.contains(born.instanceId())) {
                                this.dirtyViewMap.remove(born.instanceId());
                                queue.add(born);
                            }
                        }
                    }
                }

                json.endArray();
            }

            // after the scopes that let go of them; not without the screen, whose views the client still shows
            var released = new java.util.ArrayList<String>();
            String releasedId;
            while (screen && (releasedId = this.releasedViews.poll()) != null) {
                released.add(releasedId);
            }
            taken.released.addAll(released);
            if (!released.isEmpty()) {
                json.name("releasedViews");
                json.beginArray();
                for (var vsid : released) {
                    json.value(vsid);
                }
                json.endArray();
            }

            if (screen && this.activeViewsDue) {
                this.activeViewsDue = false;
                json.name("activeViews");
                json.beginArray();
                for (var vsid : this.viewMap.keySet()) {
                    json.value(vsid);
                }
                json.endArray();
            }
        }
        json.endObject();
    }

    /** What a message takes as given to the client while it is written ({@link #writeAndSendResponse}). */
    private static final class Taken {

        final String fragment;
        final long publications;
        final boolean activeViewsDue;
        final List<RemoteViewImpl> dirtyViews;
        final List<RemoteViewImpl> written = new java.util.ArrayList<>();
        final List<String> released = new java.util.ArrayList<>();

        Taken(String fragment, long publications, boolean activeViewsDue, List<RemoteViewImpl> dirtyViews) {
            this.fragment = fragment;
            this.publications = publications;
            this.activeViewsDue = activeViewsDue;
            this.dirtyViews = dirtyViews;
        }
    }

    /** The message did not go out: what it took is owed again, and nothing else. */
    private void giveBack(Taken taken) {
        this.lastSentFragment = taken.fragment;
        this.sentPublications = taken.publications;
        if (taken.activeViewsDue) {
            this.activeViewsDue = true;
        }
        this.releasedViews.addAll(taken.released);
        for (var view : taken.written) {
            view.redraw();
        }
        for (var view : taken.dirtyViews) {
            view.update();
        }
    }
}
