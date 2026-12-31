package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.Test;

import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.function.Registration;
import br.com.wdc.framework.commons.function.ThrowingRunnable;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.cube.PresenterBase;


/**
 * What the registry tells about its sessions, for several instances of a host: each session made here, and the release
 * of one whose client went on elsewhere.
 */
public class RemoteApplicationRegistryTest {

    /** A session with only an id and whether it was released; no socket holds it. */
    static final class FakeApp implements RemoteApplication {

        final String id;
        RemoteApplicationRegistry<FakeApp> registry;
        boolean released;
        boolean attached;
        boolean expired;
        int releases;
        int extended;
        Error releaseFailure;

        FakeApp(String id) {
            this.id = id;
        }

        @Override
        public RemoteApplicationSupport getRemote() {
            throw new UnsupportedOperationException();
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public WebSocketConnection getWsSession() {
            return null;
        }

        @Override
        public boolean keepsSessionWithoutConnection() {
            return false;
        }

        @Override
        public boolean claimIfIdle() {
            if (released || attached) {
                return false;
            }
            released = true;
            return true;
        }

        @Override
        public boolean isExpired(long now) {
            return expired;
        }

        @Override
        public void extendLife() {
            extended++;
        }

        @Override
        public boolean isReleased() {
            return released;
        }

        @Override
        public void release() {
            releases++;
            released = true;
            if (releaseFailure != null) {
                throw releaseFailure;
            }
            registry.remove(id, this);
        }

        @Override
        public PresenterBase getRootPresenter() {
            return null;
        }
    }

    private final RemoteApplicationRegistry<FakeApp> registry = new RemoteApplicationRegistry<>(RemoteAppSecurity.withKey(new byte[32]), (id, request) -> {
        var app = new FakeApp(id);
        app.registry = this.registry;
        return app;
    });

    /** Keeps what is scheduled on it, never runs it; the {@code failAt}-th periodic schedule fails. */
    static final class CountingScheduler implements ScheduledExecutor {

        final List<String> live = new ArrayList<>();
        int failAt;
        int periodic;

        private Registration keep(String name) {
            live.add(name);
            return () -> live.remove(name);
        }

        @Override
        public Registration execute(ThrowingRunnable command) {
            return keep("once");
        }

        @Override
        public Registration schedule(ThrowingRunnable command, Duration delay) {
            return keep("delayed");
        }

        @Override
        public Registration scheduleAtFixedRate(ThrowingRunnable command, Duration initialDelay, Duration period) {
            if (++periodic == failAt) {
                throw new IllegalStateException("the scheduler is full");
            }
            return keep("periodic-" + periodic);
        }

        @Override
        public Registration scheduleWithFixedDelay(ThrowingRunnable command, Duration initialDelay, Duration delay) {
            return keep("delayed-periodic");
        }
    }

    @Test
    public void aStartThatFailsHalfway_undoesWhatItScheduled_andCanStartAgain() {
        var scheduler = new CountingScheduler();
        scheduler.failAt = 2;
        var cleanUp = new Defer();

        var failure = assertThrows(IllegalStateException.class, () -> registry.init(scheduler, cleanUp));

        assertEquals("the scheduler is full", failure.getMessage());
        assertEquals("the first schedule is taken back", List.of(), scheduler.live);
        assertThrows("not started", IllegalStateException.class, registry::scheduler);

        registry.init(scheduler, cleanUp);
        assertSame(scheduler, registry.scheduler());
        assertEquals(2, scheduler.live.size());
        cleanUp.run();
        assertEquals(List.of(), scheduler.live);
    }

    @Test
    public void theCleanUpOfAnEarlierStart_runLate_leavesALaterOneRunning() {
        var scheduler = new CountingScheduler();
        var firstsCleanUp = new ArrayList<ThrowingRunnable>();
        var first = new Defer() {
            @Override
            public void push(ThrowingRunnable action) {
                firstsCleanUp.add(action);
                super.push(action);
            }
        };
        registry.init(scheduler, first);
        first.run();
        var second = new Defer();
        registry.init(scheduler, second);

        for (var action : firstsCleanUp) {
            action.run(); // the earlier start's clean-up, run again late
        }

        assertSame("still started", scheduler, registry.scheduler());
        assertEquals("the later start's two tasks", List.of("periodic-3", "periodic-4"), scheduler.live);
        second.run();
        assertEquals(List.of(), scheduler.live);
    }

    @Test
    public void aSecondStart_whileStarted_isRefused() {
        var scheduler = new CountingScheduler();
        var cleanUp = new Defer();
        registry.init(scheduler, cleanUp);

        assertThrows(IllegalStateException.class, () -> registry.init(scheduler, new Defer()));

        assertEquals("only the first start's two tasks", 2, scheduler.live.size());
        cleanUp.run();
    }

    @Test
    public void eachSessionMadeHere_isTold_once() {
        var made = new CopyOnWriteArrayList<String>();
        var registration = registry.onCreated(made::add);

        var first = registry.getOrCreate("tab-1", Map.of());
        assertSame("the same session again: nothing new", first, registry.getOrCreate("tab-1", Map.of()));
        registry.getOrCreate("tab-2", Map.of());
        assertEquals(List.of("tab-1", "tab-2"), made);

        registration.remove();
        registry.getOrCreate("tab-3", Map.of());
        assertEquals(List.of("tab-1", "tab-2"), made);
    }

    @Test
    public void aSessionWithoutSocket_isReleased_whenItsClientWentElsewhere() {
        var app = registry.getOrCreate("tab-1", Map.of());

        assertTrue(registry.releaseIdle("tab-1"));
        assertTrue(app.released);
        assertNull(registry.get("tab-1"));
        assertFalse("not here: nothing to release", registry.releaseIdle("tab-1"));
        assertFalse(registry.releaseIdle("unknown"));
    }

    @Test
    public void aSessionThatFailsWhileMade_isReleasedOutOfTheMap_andLetsItsFailureThrough() {
        var made = new FakeApp[1];
        var failing = new RemoteApplicationRegistry<FakeApp>(RemoteAppSecurity.withKey(new byte[32]), (id, request) -> {
            var app = new FakeApp(id);
            app.registry = failingRegistry[0];
            made[0] = app;
            throw new SessionNotMade(app, new IllegalStateException("the session could not be set up"));
        });
        failingRegistry[0] = failing;

        var thrown = assertThrows(IllegalStateException.class, () -> failing.getOrCreate("tab-1", Map.of()));
        assertEquals("the session could not be set up", thrown.getMessage());
        assertEquals("released once, its removal reaching the registry", 1, made[0].releases);
        assertNull(failing.get("tab-1"));
    }

    @SuppressWarnings("unchecked")
    private final RemoteApplicationRegistry<FakeApp>[] failingRegistry = new RemoteApplicationRegistry[1];

    /**
     * The expiry sweep releases an expired session no socket holds and extends one a socket holds; a session whose
     * release throws — an {@code Error} included — does not stop the sweep, which runs on a periodic task.
     */
    @Test
    public void theExpirySweep_releasesTheIdle_extendsTheAttached_andSurvivesAFailure() {
        var failing = registry.getOrCreate("failing", Map.of());
        failing.expired = true;
        failing.releaseFailure = new AssertionError("release failed");
        var idle = registry.getOrCreate("idle", Map.of());
        idle.expired = true;
        var attached = registry.getOrCreate("attached", Map.of());
        attached.expired = true;
        attached.attached = true;
        var alive = registry.getOrCreate("alive", Map.of());

        registry.removeExpireds();

        assertEquals(1, idle.releases);
        assertNull(registry.get("idle"));
        assertEquals(0, attached.releases);
        assertEquals(1, attached.extended);
        assertEquals(0, alive.releases);
        assertEquals(1, failing.releases);
        assertNull("taken out before its release, which failed", registry.get("failing"));
    }

    /** A close, the expiry and a client gone elsewhere may each come to a session: it is released once. */
    @Test
    public void aSessionIsReleasedOnce_whoeverComesToIt() {
        var app = registry.getOrCreate("tab-1", Map.of());

        assertTrue(registry.releaseIfIdle(app));
        assertFalse(registry.releaseIfIdle(app));
        assertFalse(registry.releaseIdle("tab-1"));
        assertEquals(1, app.releases);
    }

    /** A session released late takes out of the registry only itself, never the one made since under its id. */
    @Test
    public void aLateRelease_leavesTheSessionMadeSinceInPlace() {
        var old = registry.getOrCreate("tab-1", Map.of());
        registry.remove("tab-1", old);
        var made = registry.getOrCreate("tab-1", Map.of());

        old.release();

        assertSame(made, registry.get("tab-1"));
    }

    /** With a limit, sessions asked for at the same time never pass it: the check and the making are one step. */
    @Test
    public void sessionsMadeAtOnce_neverPassTheLimit() throws Exception {
        var limited = new RemoteApplicationRegistry<FakeApp>(RemoteAppSecurity.withKey(new byte[32]), (id, request) -> {
            Thread.onSpinWait(); // the making takes a moment, as a real one does
            return new FakeApp(id);
        });
        limited.setMaxSessions(5);
        var start = new java.util.concurrent.CountDownLatch(1);
        var refused = new java.util.concurrent.atomic.AtomicInteger();
        var threads = new ArrayList<Thread>();
        for (int i = 0; i < 64; i++) {
            var id = "tab-" + i;
            threads.add(Thread.ofVirtual()
                    .start(() -> {
                        try {
                            start.await();
                            limited.getOrCreate(id, Map.of());
                        } catch (CapacityExceededException full) {
                            refused.incrementAndGet();
                        } catch (InterruptedException e) {
                            Thread.currentThread()
                                    .interrupt();
                        }
                    }));
        }
        start.countDown();
        for (var thread : threads) {
            thread.join();
        }

        assertEquals(5, limited.activeSessionCount());
        assertEquals(59, refused.get());
    }

    /** A session whose socket closed and that does not outlive its connection waits its grace, then is released. */
    @Test
    public void aSessionWithoutUser_waitsItsGrace_thenIsReleased() {
        var support = HostActionsOneAtATimeTest.supportOf(new UnexpectedErrorAlertTest.FakeApp());
        support.extendLife();
        var now = System.currentTimeMillis();

        support.shortenLife();

        assertTrue(support.waitsAfterDrop());
        var grace = RemoteApplicationSupport.GRACE_AFTER_DROP.toMillis();
        assertFalse("still within its grace", support.isExpired(now + grace - 1000));
        assertTrue("past it", support.isExpired(now + grace + 1000));

        support.extendLife();
        assertFalse("a message gives it its whole life again", support.waitsAfterDrop());
        assertFalse(support.isExpired(now + grace + 1000));
    }
}
