package br.com.wdc.framework.cube.remote;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.CubeIntent;

/**
 * What an application served to remote views shares with every other: the registry of its sessions, how one is made
 * for a client and let go of, and its {@link RemoteApplicationSupport}. The application keeps only what is its own:
 *
 * <pre>
 * public class PetShopRemoteApplication extends PetShopApplication implements RemoteApplication {
 *
 *     static final RemoteHosting&lt;PetShopRemoteApplication&gt; HOSTING = new RemoteHosting&lt;&gt;(security,
 *             PetShopRemoteApplication::new);
 *
 *     private final RemoteApplicationSupport support;
 *
 *     PetShopRemoteApplication(String id) {
 *         super(PetShopApiImpls::actions);
 *         this.support = HOSTING.attach(this, id);
 *         this.useHost(this.support.clientHost());
 *     }
 *
 *     public RemoteApplicationSupport getRemote() { return this.support; }
 *
 *     public boolean keepsSessionWithoutConnection() { return this.user() != null; }
 *
 *     public void release() { HOSTING.release(this, super::release); }
 * }
 * </pre>
 *
 * @param <A> the application: a {@link CubeApplication} that is a {@link RemoteApplication}
 */
public final class RemoteHosting<A extends CubeApplication & RemoteApplication> {

    private static final Log LOG = Log.getLogger(RemoteHosting.class);

    private final RemoteApplicationRegistry<A> registry;
    private final Function<String, A> make;
    private volatile Consumer<A> made = app -> {
    };

    /**
     * @param security what signs the session ids and ciphers the connections
     * @param make     makes the application of a new session id; its constructor calls {@link #attach}
     */
    public RemoteHosting(RemoteAppSecurity security, Function<String, A> make) {
        this.make = Objects.requireNonNull(make, "make");
        this.registry = new RemoteApplicationRegistry<>(security, this::create);
    }

    /** The sessions' registry: the host's module serves it. */
    public RemoteApplicationRegistry<A> registry() {
        return this.registry;
    }

    /**
     * The limits of the sessions, as configuration gives them: at most {@code maxSessions} at once ({@code <= 0}: no
     * limit), and {@code sessionTtlSeconds} for a session to wait for its client ({@code 0}: released when the
     * connection closes; {@code < 0}: {@link RemoteApplicationSupport#DEFAULT_LIFE_SPAN}).
     */
    public RemoteHosting<A> withLimits(int maxSessions, int sessionTtlSeconds) {
        if (maxSessions > 0) {
            this.registry.setMaxSessions(maxSessions);
            LOG.info("Session limit configured: maxSessions={}", maxSessions);
        }
        if (sessionTtlSeconds == 0) {
            this.registry.setSessionLifeSpan(Duration.ZERO);
            LOG.info("Session TTL disabled: sessions released immediately on disconnect");
        } else if (sessionTtlSeconds > 0) {
            this.registry.setSessionLifeSpan(Duration.ofSeconds(sessionTtlSeconds));
            LOG.info("Session TTL configured: {}s", sessionTtlSeconds);
        }
        return this;
    }

    /**
     * The limits of one client address, as configuration gives them: at most {@code sessionsPerAddress} sessions alive at
     * once, and {@code sessionInitsPerMinute} session ids a minute ({@code <= 0}: no limit, each). A client that loops
     * asking for ids and opening sockets then fills its own share, not the host.
     */
    public RemoteHosting<A> withAddressLimits(int sessionsPerAddress, int sessionInitsPerMinute) {
        this.registry.setSessionsPerAddress(sessionsPerAddress);
        this.registry.setSessionInitsPerMinute(sessionInitsPerMinute);
        if (sessionsPerAddress > 0 || sessionInitsPerMinute > 0) {
            LOG.info("Limits per client address: sessionsPerAddress={}, sessionInitsPerMinute={}", sessionsPerAddress,
                    sessionInitsPerMinute);
        }
        return this;
    }

    /** Runs {@code made} for each application made, once it started and before the registry has it. */
    public RemoteHosting<A> whenMade(Consumer<A> made) {
        this.made = Objects.requireNonNull(made, "made");
        return this;
    }

    /**
     * The support of {@code app}, made in its constructor: it navigates through the application, and its session is in
     * this registry. The application keeps it ({@link RemoteApplication#getRemote}) and installs
     * {@link RemoteApplicationSupport#clientHost()}; once it is made, the hosting draws its first view.
     */
    public RemoteApplicationSupport attach(A app, String id) {
        var support = new RemoteApplicationSupport(id, new RemoteApplicationSupport.Host() {
            @Override
            public CubeApplication getCubeApp() {
                return app;
            }

            @Override
            public RemoteApplicationRegistry<?> getRegistry() {
                return RemoteHosting.this.registry;
            }

            @Override
            public void performGo(CubeIntent intent) {
                app.flip(intent);
            }

            @Override
            public boolean isAuthenticated() {
                return app.keepsSessionWithoutConnection();
            }
        }, this.registry.getSecurity());
        return support;
    }

    /**
     * Lets go of {@code app} once, whatever comes to it first (a close, the expiry, its client gone elsewhere):
     * {@code releaseApp} releases the application itself (its presenters), then the session leaves the registry.
     */
    public void release(A app, Runnable releaseApp) {
        if (!app.getRemote()
                .release()) {
            return;
        }
        try {
            releaseApp.run();
        } catch (RuntimeException caught) {
            LOG.error("Releasing remote session {}", RemoteAppSecurity.logName(app.getId()), caught);
        } finally {
            this.registry.remove(app.getId(), app);
        }
    }

    /**
     * Runs {@code action} for each live application, each off the caller's thread, on the registry's scheduler: each
     * waits for its own action in progress. A failure is logged, and the others still run.
     *
     * @throws IllegalStateException when the registry is not started
     */
    public void forEachApplication(Consumer<A> action) {
        var scheduler = this.registry.scheduler();
        for (var app : this.registry.applications()) {
            Runnable task = () -> {
                try {
                    action.accept(app);
                } catch (RuntimeException e) {
                    LOG.warn("Telling remote session {}", RemoteAppSecurity.logName(app.getId()), e);
                }
            };
            scheduler.execute(task::run);
        }
    }

    /** Makes the application of a new session for a client: its first view, its life span, then the connection's request. */
    private A create(String appId, Map<String, Object> request) {
        var app = this.make.apply(appId);
        try {
            app.getRemote()
                    .postConstruct(app);
            app.getRemote()
                    .setLifeSpan(this.registry.getSessionLifeSpan());
            app.getRemote()
                    .start(request);
            this.made.accept(app);
        } catch (Throwable caught) {
            // a checked failure rethrown as it was too: the session is let go of, and the connection closes; a failure
            // of the release is kept in it, not thrown in its place
            try {
                app.release();
            } catch (Throwable releaseFailed) {
                caught.addSuppressed(releaseFailed);
            }
            throw caught;
        }
        return app;
    }
}
