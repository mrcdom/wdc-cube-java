package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.function.Registration;
import br.com.wdc.framework.commons.function.ThrowingRunnable;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.CubePlace;
import br.com.wdc.framework.cube.EmptyScope;
import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.PresenterBase;

/** What every remote application shares: its making, its host, its release once, and the key its ids are signed with. */
public class RemoteHostingTest {

    static final class Root extends AbstractCubePresenter<HostedApp, EmptyScope> {

        Root(HostedApp app) {
            super(app, new EmptyScope());
        }
    }

    static final CubePlace ROOT = CubePlace.root("root", Root::new);

    static final class HostedApp extends CubeApplication implements RemoteApplication {

        private final RemoteHosting<HostedApp> hosting;
        private final RemoteApplicationSupport support;
        int releases;
        /** What its release throws, when it fails. */
        RuntimeException releaseFailure;

        HostedApp(String id, RemoteHosting<HostedApp> hosting) {
            super(List.of(ROOT));
            this.hosting = hosting;
            this.support = hosting.attach(this, id);
            this.useHost(this.support.clientHost());
        }

        @Override
        public RemoteApplicationSupport getRemote() {
            return this.support;
        }

        @Override
        public PresenterBase getRootPresenter() {
            return this.presenterMap.get(ROOT.getId());
        }

        @Override
        public boolean keepsSessionWithoutConnection() {
            return false;
        }

        @Override
        public void release() {
            this.hosting.release(this, () -> {
                this.releases++;
                super.release();
            });
            if (this.releaseFailure != null) {
                throw this.releaseFailure;
            }
        }
    }

    private static RemoteHosting<HostedApp> hosting(RemoteAppSecurity security) {
        var holder = new Object() {
            RemoteHosting<HostedApp> hosting;
        };
        holder.hosting = new RemoteHosting<>(security, id -> new HostedApp(id, holder.hosting));
        return holder.hosting;
    }

    /** Runs a command at once, on the caller's thread; schedules nothing else. */
    static final class InlineScheduler implements ScheduledExecutor {

        int executed;

        @Override
        public Registration execute(ThrowingRunnable command) {
            this.executed++;
            command.run();
            return Registration.noop();
        }

        @Override
        public Registration schedule(ThrowingRunnable command, Duration delay) {
            return Registration.noop();
        }

        @Override
        public Registration scheduleAtFixedRate(ThrowingRunnable command, Duration initialDelay, Duration period) {
            return Registration.noop();
        }

        @Override
        public Registration scheduleWithFixedDelay(ThrowingRunnable command, Duration initialDelay, Duration delay) {
            return Registration.noop();
        }
    }

    private static Map<String, Object> firstMessage() {
        var request = new HashMap<String, Object>();
        request.put(RemoteDataSecurity.CHANNEL_KEY, new byte[32]);
        return request;
    }

    @Test
    public void aSessionMade_hasTheHostInstalled_andIsReleasedOnce() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var made = new ArrayList<HostedApp>();
        var hosting = hosting(security).whenMade(made::add);
        var id = security.newSessionId();

        var app = hosting.registry()
                .getOrCreate(id, firstMessage());

        assertEquals(List.of(app), made);
        assertSame(app, hosting.registry()
                .get(id));
        app.clientPersistentStore()
                .set("note", "kept by the client");
        assertEquals("the host's storage", "kept by the client", app.getRemote()
                .getClientStorage()
                .persistent()
                .get("note"));

        app.release();
        app.release();

        assertEquals(1, app.releases);
        assertTrue(app.isReleased());
        assertNull("the session left the registry", hosting.registry()
                .get(id));
    }

    @Test
    public void aMakingThatFails_releasesWhatItMade_andTheRegistryHasNothing() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var made = new AtomicReference<HostedApp>();
        var hosting = hosting(security).whenMade(app -> {
            made.set(app);
            throw new IllegalStateException("the first navigation failed");
        });
        var id = security.newSessionId();

        assertThrows(IllegalStateException.class, () -> hosting.registry()
                .getOrCreate(id, firstMessage()));

        assertEquals(1, made.get().releases);
        assertNull(hosting.registry()
                .get(id));
    }

    @Test
    public void aMakingThatFails_andWhoseReleaseFailsToo_throwsTheMakingsFailure_withTheReleasesKeptInIt() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var releaseFailure = new IllegalStateException("the release failed");
        var hosting = hosting(security).whenMade(app -> {
            app.releaseFailure = releaseFailure;
            throw new IllegalStateException("the first navigation failed");
        });

        var thrown = assertThrows(IllegalStateException.class, () -> hosting.registry()
                .getOrCreate(security.newSessionId(), firstMessage()));

        assertEquals("the first navigation failed", thrown.getMessage());
        assertSame(releaseFailure, thrown.getSuppressed()[0]);
    }

    @Test
    public void eachApplication_isTold_onTheRegistrysScheduler() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var hosting = hosting(security);
        var scheduler = new InlineScheduler();
        var cleanUp = new Defer();
        hosting.registry()
                .init(scheduler, cleanUp);
        var first = hosting.registry()
                .getOrCreate(security.newSessionId(), firstMessage());
        var second = hosting.registry()
                .getOrCreate(security.newSessionId(), firstMessage());
        var told = new ArrayList<HostedApp>();
        int before = scheduler.executed;

        hosting.forEachApplication(told::add);
        cleanUp.close();

        assertEquals(2, told.size());
        assertTrue(told.contains(first) && told.contains(second));
        assertEquals("each one off the caller's thread", 2, scheduler.executed - before);
    }

    @Test
    public void aRegistryNotStarted_refusesToTellTheApplications() {
        var hosting = hosting(RemoteAppSecurity.withKey(new byte[32]));

        var refused = assertThrows(IllegalStateException.class, () -> hosting.forEachApplication(app -> {
        }));

        assertTrue(refused.getMessage()
                .contains("init(scheduler, cleanUp)"));
    }

    @Test
    public void aRegistry_needsAScheduler() {
        var registry = hosting(RemoteAppSecurity.withKey(new byte[32])).registry();

        assertThrows(NullPointerException.class, () -> registry.init(null, new Defer()));
    }

    @Test
    public void aStoppedRegistry_isNotStarted() {
        var registry = hosting(RemoteAppSecurity.withKey(new byte[32])).registry();
        var scheduler = new InlineScheduler();
        var cleanUp = new Defer();
        registry.init(scheduler, cleanUp);
        assertSame(scheduler, registry.scheduler());

        cleanUp.close();

        assertThrows(IllegalStateException.class, registry::scheduler);
    }

    @Test
    public void theLimits_goToTheRegistry() {
        var hosting = hosting(RemoteAppSecurity.withKey(new byte[32])).withLimits(3, 0);

        assertEquals(java.time.Duration.ZERO, hosting.registry()
                .getSessionLifeSpan());
    }

    @Test
    public void theSigningKey_isTheSameForTheSameSecretAndLabel_only() {
        var key = RemoteSigningKey.from("a-long-random-secret", "app/remote-ids/v1");

        assertEquals(32, key.length);
        assertArrayEquals(key, RemoteSigningKey.from("a-long-random-secret", "app/remote-ids/v1"));
        assertFalse(Arrays.equals(key, RemoteSigningKey.from("another-long-random-secret", "app/remote-ids/v1")));
        assertFalse(Arrays.equals(key, RemoteSigningKey.from("a-long-random-secret", "app/remote-ids/v2")));
    }

    @Test
    public void withoutASecret_thereIsNoSigningKey() {
        assertThrows(IllegalStateException.class, () -> RemoteSigningKey.from(" ", "app/remote-ids/v1"));
        assertThrows(IllegalStateException.class, () -> RemoteSigningKey.from(null, "app/remote-ids/v1"));
    }
}
