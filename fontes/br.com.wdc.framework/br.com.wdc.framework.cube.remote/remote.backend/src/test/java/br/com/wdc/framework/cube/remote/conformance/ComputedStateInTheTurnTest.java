package br.com.wdc.framework.cube.remote.conformance;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import org.junit.After;
import org.junit.Test;

import com.google.gson.JsonParser;

import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import br.com.wdc.framework.cube.remote.RemoteDispatcher;

/**
 * What changes in a scope goes to the client at once, also while an action outside a message runs (a load's answer):
 * the business tells its status as it happens. The presenters' computed state is their code, and runs only in a turn of
 * the actions, never beside one: it goes in a write after the action.
 */
public class ComputedStateInTheTurnTest {

    private final RemoteAppSecurity security = RemoteAppSecurity.withKey(new byte[32]);
    private final RemoteApplicationRegistry<ConformanceApplication> registry = ConformanceApplication.registry(security);
    private final RemoteDispatcher dispatcher = new RemoteDispatcher(registry);
    private final String appId = security.newSessionId();
    private final CountDownLatch release = new CountDownLatch(1);
    private ConformanceApplication app;

    @After
    public void stop() {
        release.countDown();
        if (app != null) {
            app.release();
        }
    }

    private void handshake(HostConformanceTest.FakeConnection connection, int answered) {
        dispatcher.connected(RemoteAppSecurity.routeOf(appId), connection);
        dispatcher.received(RemoteAppSecurity.routeOf(appId), connection, HostConformanceTest
                .withClientKey(JsonParser.parseString(
                        "{\"requestId\": " + answered + ", \"clientKey\": \"$clientKey\", \"appId\": \"$appId\", \"protocol\": 3}"), appId)
                .toString());
    }

    private ConformanceApplication started(HostConformanceTest.FakeConnection connection) {
        handshake(connection, -1);
        dispatcher.received(RemoteAppSecurity.routeOf(appId), connection, "{\"requestId\": 0, \"event\": [\"7b32e816a191:0:2\"], \"storage\": {}}");
        return registry.get(appId);
    }

    /** An action outside a message, which holds the turn until {@link #release}. */
    private Thread holdTheTurn(Runnable inside, AtomicBoolean running) throws InterruptedException {
        var started = new CountDownLatch(1);
        var action = Thread.ofVirtual()
                .start(() -> app.runAction(() -> {
                    running.set(true);
                    inside.run();
                    started.countDown();
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread()
                                .interrupt();
                    }
                    running.set(false);
                }));
        assertTrue(started.await(5, TimeUnit.SECONDS));
        return action;
    }

    private static boolean awaitSent(HostConformanceTest.FakeConnection connection, Predicate<String> message)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            List<String> sent;
            synchronized (connection) {
                sent = new ArrayList<>(connection.sent);
            }
            if (sent.stream()
                    .anyMatch(message)) {
                return true;
            }
            Thread.sleep(10);
        }
        return false;
    }

    @Test
    public void aChangeDuringAnActionOutsideAMessage_goesAtOnce_andThePresentersCodeWaitsForTheAction()
            throws Exception {
        var connection = new HostConformanceTest.FakeConnection();
        app = started(connection);
        var running = new AtomicBoolean();
        var besideAnAction = new AtomicBoolean();
        var committedAfter = new CountDownLatch(1);
        app.onCommitComputedState = () -> {
            if (running.get()) {
                besideAnAction.set(true);
            } else {
                committedAfter.countDown();
            }
        };
        var counter = (ConformanceApplication.CounterPresenter) app.getRootPresenter();

        var action = holdTheTurn(() -> counter.scope()
                .count
                .set(41), running);

        // the background flush (the registry's, which a test runs itself)
        assertTrue("written, without waiting for the action", app.flushDirtyViews());
        assertTrue("the change went while the action still runs", awaitSent(connection, m -> m.contains("\"count\":41")));
        assertTrue(running.get());

        release.countDown();
        action.join(5_000);
        app.flushDirtyViews();
        assertTrue("the computed state went once the action ended", committedAfter.await(5, TimeUnit.SECONDS));
        assertFalse("the presenters' code never ran beside the action", besideAnAction.get());
    }

    @Test
    public void aWriteDuringAnActionOutsideAMessage_neverReadsTheAddressFromThePresenters() throws Exception {
        var connection = new HostConformanceTest.FakeConnection();
        app = started(connection);
        var running = new AtomicBoolean();
        var besideAnAction = new AtomicBoolean();
        app.onPublishParameters = () -> {
            if (running.get() && !app.isNavigating()) {
                besideAnAction.set(true);
            }
        };
        var counter = (ConformanceApplication.CounterPresenter) app.getRootPresenter();

        var action = holdTheTurn(() -> counter.scope()
                .count
                .set(7), running);
        assertTrue(app.flushDirtyViews());
        assertTrue(awaitSent(connection, m -> m.contains("\"count\":7")));
        // a keep-alive, answered while the action runs
        dispatcher.received(RemoteAppSecurity.routeOf(appId), connection, "{\"requestId\": 1, \"event\": [\"7b32e816a191:0:2\"]}");
        assertTrue(awaitSent(connection, m -> m.contains("\"requestId\":1")));
        assertFalse("the presenters' publishParameters never ran beside the action", besideAnAction.get());

        release.countDown();
        action.join(5_000);
    }

    @Test
    public void anAnswerDuringANavigationOutsideAMessage_goesWithoutTheScreen() throws Exception {
        var connection = new HostConformanceTest.FakeConnection();
        app = started(connection);
        var inside = new CountDownLatch(1);
        ConformanceApplication.CounterPresenter.duringApply = scope -> {
            scope.count.set(99);
            inside.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread()
                        .interrupt();
            }
        };
        try {
            var navigation = Thread.ofVirtual()
                    .start(() -> app.runAction(() -> app.flip(br.com.wdc.framework.cube.CubeIntent.parse("counter"))));
            assertTrue(inside.await(5, TimeUnit.SECONDS));
            assertTrue(app.isNavigating());

            dispatcher.received(RemoteAppSecurity.routeOf(appId), connection, "{\"requestId\": 1, \"event\": [\"7b32e816a191:0:2\"]}");
            assertTrue("answered while the navigation runs", awaitSent(connection, m -> m.contains("\"requestId\":1")));
            String answer;
            synchronized (connection) {
                answer = connection.sent.get(connection.sent.size() - 1);
            }
            for (var field : List.of("scopes", "releasedViews", "activeViews", "uri")) {
                assertFalse("no " + field + " in " + answer, answer.contains("\"" + field + "\""));
            }

            release.countDown();
            navigation.join(5_000);
            app.flushDirtyViews();
            assertTrue("the screen goes once the navigation ended", awaitSent(connection, m -> m.contains("\"count\":99")));
        } finally {
            ConformanceApplication.CounterPresenter.duringApply = scope -> {
                // NOOP
            };
        }
    }

    @Test
    public void aReconnectionDuringAnActionOutsideAMessage_isAnsweredAtOnce_andHoldsBackNoTakeover() throws Exception {
        var first = new HostConformanceTest.FakeConnection();
        app = started(first);
        var running = new AtomicBoolean();
        var action = holdTheTurn(() -> {
        }, running);

        var second = new HostConformanceTest.FakeConnection();
        var reconnection = Thread.ofVirtual()
                .start(() -> handshake(second, 0));
        reconnection.join(5_000);
        assertFalse("the handshake ended while the action runs", reconnection.isAlive());
        assertTrue("its answer went", awaitSent(second, m -> m.contains("serverKey")));

        var third = new HostConformanceTest.FakeConnection();
        var takeover = Thread.ofVirtual()
                .start(() -> {
                    dispatcher.connected(RemoteAppSecurity.routeOf(appId), third);
                    dispatcher.closed(RemoteAppSecurity.routeOf(appId), second);
                });
        takeover.join(5_000);
        assertFalse("the takeover and the close did not wait for the action", takeover.isAlive());
        assertTrue(running.get());

        release.countDown();
        action.join(5_000);
    }
}
