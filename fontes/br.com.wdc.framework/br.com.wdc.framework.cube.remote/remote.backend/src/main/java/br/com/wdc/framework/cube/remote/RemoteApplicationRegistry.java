package br.com.wdc.framework.cube.remote;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Consumer;

import br.com.wdc.framework.commons.concurrent.PerMinuteLimit;
import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.function.Registration;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.util.Defer;

/**
 * Generic lifecycle and lookup registry for {@link RemoteApplication} sessions.
 * <p>
 * Each application type has its own registry instance — no shared global state. Manages periodic flush (50ms tick) and
 * session expiry (30s check).
 *
 * @param <T> the concrete RemoteApplication subclass
 */
public final class RemoteApplicationRegistry<T extends RemoteApplication> {

    private static final Log LOG = Log.getLogger(RemoteApplicationRegistry.class);

    private static final Duration FLUSH_INTERVAL = Duration.ofMillis(50);
    private static final Duration EXPIRY_CHECK_INTERVAL = Duration.ofSeconds(30);
    static final long WAKEUP_MIN_GAP_NANOS = Duration.ofMillis(16).toNanos();

    private final ConcurrentHashMap<String, T> instanceMap = new ConcurrentHashMap<>();

    /**
     * The client address each session was made for, written under the capacity's lock in the step that makes it: the
     * next session asked for in a burst counts it at once, before its connection says where it is.
     */
    private final ConcurrentHashMap<String, String> addressOf = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<T> dirtyAppQueue = new ConcurrentLinkedQueue<>();

    /** What runs the background work, from {@link #init} until it stops; {@code null} outside. */
    private final AtomicReference<Start> started = new AtomicReference<>();

    private final RemoteAppSecurity security;
    /** Makes the check against the limit and the making one step, when there is a limit. */
    private final Object capacityLock = new Object();
    private final BiFunction<String, Map<String, Object>, T> factory;

    private final CopyOnWriteArrayList<MessageListener> messageListeners = new CopyOnWriteArrayList<>();

    private final CopyOnWriteArrayList<Consumer<String>> createdListeners = new CopyOnWriteArrayList<>();

    /** Told after each client message the host handled: how long it took, and whether it failed. */
    @FunctionalInterface
    public interface MessageListener {

        void onMessage(long nanos, boolean failed);
    }

    /**
     * Maximum number of concurrent application sessions. {@code -1} (default) means unlimited.
     */
    private int maxSessions = -1;

    /** The most sessions alive at once of one client address; {@code <= 0} (default): no limit. */
    private volatile int sessionsPerAddress = -1;

    /** The most session ids one client address takes per minute; {@code <= 0} (default): no limit. */
    private volatile int sessionInitsPerMinute = -1;

    private final PerMinuteLimit sessionInits = new PerMinuteLimit(() -> this.sessionInitsPerMinute, Clock.systemUTC());

    /**
     * TTL for authenticated sessions after WebSocket disconnect. {@code Duration.ZERO} means immediate release (no
     * cache). Default: {@link RemoteApplicationSupport#DEFAULT_LIFE_SPAN}.
     */
    private Duration sessionLifeSpan = RemoteApplicationSupport.DEFAULT_LIFE_SPAN;

    /**
     * @param security the host's signatures: of the session ids it hands out, and of the addresses its sessions send
     * @param factory creates a new application instance given (appId, initialRequest)
     */
    public RemoteApplicationRegistry(RemoteAppSecurity security, BiFunction<String, Map<String, Object>, T> factory) {
        this.security = java.util.Objects.requireNonNull(security, "security");
        this.factory = factory;
    }

    /** The host's signatures: each session it makes signs with them, and the routes check the ids with them. */
    public RemoteAppSecurity getSecurity() {
        return security;
    }

    /**
     * Sets the maximum number of concurrent sessions. {@code -1} disables the limit (default).
     */
    public void setMaxSessions(int maxSessions) {
        this.maxSessions = maxSessions;
    }

    /**
     * The most sessions alive at once of one client address, as the host resolves it ({@code <= 0}: no limit, the
     * default): one more is refused to that address alone, as a host at capacity, and every other client goes on. Set it
     * high enough for the clients that share one address (an office behind its NAT).
     */
    public void setSessionsPerAddress(int sessionsPerAddress) {
        this.sessionsPerAddress = sessionsPerAddress;
    }

    /** The most session ids one client address takes per minute ({@code <= 0}: no limit, the default). */
    public void setSessionInitsPerMinute(int sessionInitsPerMinute) {
        this.sessionInitsPerMinute = sessionInitsPerMinute;
    }

    /**
     * Counts a session id that {@code address} asks for: {@code 0} when it may take one, or else the seconds it waits
     * ({@link #setSessionInitsPerMinute}). An unknown address ({@code null}) is not counted.
     */
    public long admitSessionInit(String address) {
        return this.sessionInits.count(address);
    }

    /**
     * Asks to be told after each client message the host handles (the transport calls {@link #messageHandled}): what
     * an application measures, without the framework taking a metrics library.
     */
    public Registration onMessage(MessageListener listener) {
        messageListeners.add(listener);
        return () -> messageListeners.remove(listener);
    }

    /**
     * Asks to be told of each session whose client arrives here, with its id: made here, or attached again by a
     * reconnection ({@link #arrived}). With several instances of the host, it means the client is here now: another
     * instance holding a copy of that session can let go of it ({@link #releaseIdle}).
     */
    public Registration onCreated(Consumer<String> listener) {
        createdListeners.add(listener);
        return () -> createdListeners.remove(listener);
    }

    /**
     * Releases the session {@code appId} if it is here and no socket holds it: its client went on elsewhere. One with a
     * socket is kept — its client is still here.
     *
     * @return {@code true} if it was released
     */
    public boolean releaseIdle(String appId) {
        var app = get(appId);
        return app != null && releaseIfIdle(app);
    }

    /**
     * Releases the session if no socket holds it, in one step: it is claimed ({@link RemoteApplication#claimIfIdle}, in
     * one step with a socket attaching), taken out of the registry — itself, not a session made since under the same
     * id — and released. A close, the expiry sweep and a client gone elsewhere all release through here, so only one of
     * them, at most, releases it, and a reconnection never attaches to a session being torn down.
     *
     * @return {@code true} if this call released it
     */
    public boolean releaseIfIdle(RemoteApplication app) {
        if (!app.claimIfIdle()) {
            return false;
        }
        if (instanceMap.remove(app.getId(), app)) {
            addressOf.remove(app.getId());
        }
        app.release();
        return true;
    }

    /** Called by the transport after handling a client message of a session. */
    public void messageHandled(long nanos, boolean failed) {
        for (var listener : messageListeners) {
            try {
                listener.onMessage(nanos, failed);
            } catch (RuntimeException e) {
                LOG.warn("A message listener failed", e);
            }
        }
    }

    /** The sessions alive now, as they are at this moment. */
    public java.util.Collection<T> applications() {
        return List.copyOf(instanceMap.values());
    }

    /** The sessions alive now. */
    public int activeSessionCount() {
        return instanceMap.size();
    }

    public boolean isFull() {
        return maxSessions > 0 && instanceMap.size() >= maxSessions;
    }

    /**
     * Sets the TTL for authenticated sessions after WebSocket disconnect. Use {@code Duration.ZERO} to disable caching
     * (immediate release).
     */
    public void setSessionLifeSpan(Duration sessionLifeSpan) {
        this.sessionLifeSpan = sessionLifeSpan != null ? sessionLifeSpan : RemoteApplicationSupport.DEFAULT_LIFE_SPAN;
    }

    public Duration getSessionLifeSpan() {
        return sessionLifeSpan;
    }

    /** Returns true when no session outlives its connection (TTL = 0): each waits only {@link RemoteApplicationSupport#GRACE_AFTER_DROP}. */
    public boolean isImmediateRelease() {
        return sessionLifeSpan.isZero();
    }

    /**
     * Starts the background work on {@code scheduler}: the flush of the views changed off a message, and the release of
     * the expired sessions. Without them a page draws what its last answer carried and never what changed after it, so
     * the scheduler is required. {@code cleanUp} stops both and empties the queue of the sessions waiting for a flush, and a
     * start after it starts again. A start that
     * fails halfway undoes what it scheduled and leaves the registry not started; the clean-up of a start stops only
     * that start, never a later one.
     *
     * @throws IllegalStateException when it is started already: a second start would leave the first's work running
     *             on a scheduler the caller may stop
     */
    public void init(ScheduledExecutor scheduler, Defer cleanUp) {
        Objects.requireNonNull(scheduler, "scheduler: the registry flushes the views and releases the sessions on it");
        Objects.requireNonNull(cleanUp, "cleanUp");
        var start = new Start(scheduler);
        if (!this.started.compareAndSet(null, start)) {
            throw new IllegalStateException("The remote registry is started already");
        }
        Registration expiry = null;
        Registration flush;
        try {
            expiry = scheduler.scheduleAtFixedRate(
                    this::removeExpireds,
                    EXPIRY_CHECK_INTERVAL,
                    EXPIRY_CHECK_INTERVAL);
            flush = scheduler.scheduleAtFixedRate(
                    this::executeBackgroundFlush,
                    FLUSH_INTERVAL,
                    FLUSH_INTERVAL);
        } catch (RuntimeException | Error failed) {
            if (expiry != null) {
                expiry.remove();
            }
            this.started.compareAndSet(start, null);
            throw failed;
        }
        var expiryOfThisStart = expiry;
        cleanUp.push(() -> {
            expiryOfThisStart.remove();
            flush.remove();
            if (this.started.compareAndSet(start, null)) {
                // what waited for a flush goes with the start that would have made it: a later start flushes what
                // changes after it, each session queued again by its next change
                T waiting;
                while ((waiting = this.dirtyAppQueue.poll()) != null) {
                    waiting.dirtyQueued()
                            .set(false);
                }
                LOG.info("RemoteApplicationRegistry stopped");
            }
        });
        LOG.info("RemoteApplicationRegistry initialized");
    }

    /**
     * What runs the background work, once {@link #init} started it.
     *
     * @throws IllegalStateException when the registry is not started
     */
    public ScheduledExecutor scheduler() {
        var start = this.started.get();
        if (start == null) {
            throw new IllegalStateException("the registry is not started: init(scheduler, cleanUp) starts it");
        }
        return start.scheduler();
    }

    public T get(String appId) {
        if (appId == null || appId.isBlank()) {
            return null;
        }
        return instanceMap.get(appId);
    }

    /**
     * The session {@code appId}, made from {@code request} when it is not here. With a limit to sessions, the check and
     * the making are one step: two made at once would both find a place left, and pass the limit.
     *
     * @throws CapacityExceededException when it is not here and the host has its most sessions alive
     */
    public T getOrCreate(String appId, Map<String, Object> request) {
        return this.getOrCreate(appId, request, null);
    }

    /**
     * The session {@code appId}, made from {@code request} for a client at {@code address} when it is not here: also
     * refused when that address has its most sessions alive ({@link #setSessionsPerAddress}).
     *
     * @throws CapacityExceededException when it is not here and the host, or the address, has its most sessions alive
     */
    public T getOrCreate(String appId, Map<String, Object> request, String address) {
        T existing = instanceMap.get(appId);
        if (existing != null) {
            return existing;
        }
        var created = new boolean[1];
        T app;
        var perAddress = address == null ? -1 : this.sessionsPerAddress;
        if (maxSessions < 1 && perAddress < 1) {
            app = this.create(appId, request, created);
        } else {
            synchronized (this.capacityLock) {
                existing = instanceMap.get(appId);
                if (existing != null) {
                    return existing;
                }
                if (isFull()) {
                    throw CapacityExceededException.server(maxSessions);
                }
                if (perAddress > 0 && this.aliveAt(address) >= perAddress) {
                    LOG.warn("Session refused: {} has {} sessions alive", address, perAddress);
                    throw CapacityExceededException.perAddress(address, perAddress);
                }
                if (address != null) {
                    addressOf.put(appId, address);
                }
                try {
                    app = this.create(appId, request, created);
                } catch (RuntimeException | Error failed) {
                    addressOf.remove(appId);
                    throw failed;
                }
            }
        }
        if (created[0]) {
            arrived(appId);
        }
        return app;
    }

    /** The sessions alive now that were made for a client at {@code address}. */
    private int aliveAt(String address) {
        int count = 0;
        for (var entry : addressOf.entrySet()) {
            var app = instanceMap.get(entry.getKey());
            if (app != null && !app.isReleased() && address.equals(entry.getValue())) {
                count++;
            }
        }
        return count;
    }

    private T create(String appId, Map<String, Object> request, boolean[] created) {
        try {
            return instanceMap.computeIfAbsent(appId, id -> {
                created[0] = true;
                return factory.apply(id, request);
            });
        } catch (SessionNotMade notMade) {
            // out of the map's computation: the release may reach the registry. A failure of the release is kept in
            // the making's, not thrown in its place
            var caught = notMade.getCause();
            try {
                notMade.app()
                        .release();
            } catch (RuntimeException | Error releaseFailed) {
                caught.addSuppressed(releaseFailed);
            }
            if (caught instanceof Error error) {
                throw error;
            }
            throw (RuntimeException) caught;
        }
    }

    /**
     * Tells the listeners ({@link #onCreated}) that the session's client is here now: when it is made, and when a
     * socket attaches to it again — a client that went on elsewhere and came back makes the copy left there idle.
     */
    public void arrived(String appId) {
        for (var listener : createdListeners) {
            try {
                listener.accept(appId);
            } catch (RuntimeException e) {
                LOG.warn("A session listener failed", e);
            }
        }
    }

    /**
     * Takes the session out of the registry, if it is still the one registered under its id: a session released late
     * never takes out the one made since in its place.
     */
    public boolean remove(String appId, RemoteApplication app) {
        if (appId == null) {
            return false;
        }
        if (instanceMap.remove(appId, app)) {
            addressOf.remove(appId);
            return true;
        }
        return false;
    }

    public void enqueueDirty(RemoteApplication app) {
        if (app == null) {
            return;
        }
        if (app.dirtyQueued().compareAndSet(false, true)) {
            @SuppressWarnings("unchecked")
            T typed = (T) app;
            dirtyAppQueue.offer(typed);
        }
    }

    /**
     * Wakes the flush for {@code app} soon: no sooner than the least gap between wake-ups
     * ({@code WAKEUP_MIN_GAP_NANOS}), so changes made close together go in one write.
     */
    public void flushSoon(RemoteApplication app) {
        if (app == null) {
            return;
        }

        long now = System.nanoTime();
        long last = app.getLastWakeupNanos();
        if (now - last < WAKEUP_MIN_GAP_NANOS) {
            return;
        }
        app.setLastWakeupNanos(now);

        var start = this.started.get();
        if (start == null) {
            return; // not started, or stopped: no page is served
        }
        var scheduler = start.scheduler();

        scheduler.execute(() -> {
            try {
                if (!app.flushDirtyViews()) {
                    enqueueDirty(app); // busy now: the background flush takes it
                }
            } catch (@SuppressWarnings("java:S1181") Throwable e) {
                LOG.error("Immediate flush error for app {}", RemoteAppSecurity.logName(app.getId()), e);
            }
        });
    }

    /**
     * Releases each expired session no socket holds, and extends the life of one a socket holds. Runs on a periodic
     * task: whatever one session throws is logged and the sweep goes on — a periodic task that throws is never run
     * again, and no session would expire after it.
     */
    void removeExpireds() {
        removeExpireds(System.currentTimeMillis());
    }

    /** {@link #removeExpireds()} as at {@code now} (epoch millis). */
    public void removeExpireds(long now) {
        for (var app : instanceMap.values()) {
            try {
                if (!app.isExpired(now)) {
                    continue;
                }
                // its life was cut when its socket closed, and it came to outlive its connection since (a sign-in that
                // ended after the drop): it gets the whole life of one that does
                if (app.keepsSessionWithoutConnection() && !isImmediateRelease() && app.waitsAfterDrop()) {
                    app.extendLife();
                    continue;
                }
                if (!releaseIfIdle(app)) {
                    app.extendLife();
                }
            } catch (@SuppressWarnings("java:S1181") Throwable e) {
                LOG.error("Expiry error for app {}", RemoteAppSecurity.logName(app.getId()), e);
            }
        }
    }

    /**
     * Flushes each dirty session, from this one thread. A session busy now (a slow action holds it, or its socket is slow
     * to take an answer) is not waited for: it goes back to the queue for the next tick, after the others are served.
     * Whatever one session throws is logged and the others are served: a periodic task that throws is never run again,
     * and no session would get a push after it.
     */
    void executeBackgroundFlush() {
        List<T> busy = null;
        T app;
        while ((app = dirtyAppQueue.poll()) != null) {
            try {
                if (!app.flushDirtyViews()) {
                    if (busy == null) {
                        busy = new ArrayList<>();
                    }
                    busy.add(app);
                }
            } catch (@SuppressWarnings("java:S1181") Throwable e) {
                LOG.error("Background flush error for app {}", RemoteAppSecurity.logName(app.getId()), e);
            }
        }
        if (busy != null) {
            busy.forEach(this::enqueueDirty);
        }
    }

    /** One start of the background work: its clean-up stops it only while it is the registry's. */
    private record Start(ScheduledExecutor scheduler) {
    }

}
