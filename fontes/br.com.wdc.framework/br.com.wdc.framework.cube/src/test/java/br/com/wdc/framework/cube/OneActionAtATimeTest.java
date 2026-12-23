package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

/** The actions of one application run one at a time; an action that runs another one runs it at once. */
public class OneActionAtATimeTest {

    static class BuyPresenter extends AbstractCubePresenter<GuardedActionTest.RecordingApp, EmptyScope> {

        final List<String> calls = Collections.synchronizedList(new ArrayList<>());
        final CountDownLatch firstStarted = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);

        final Action slowBuy = action(() -> {
            calls.add("first started");
            firstStarted.countDown();
            releaseFirst.await(5, TimeUnit.SECONDS);   // waits on the network
            calls.add("first done");
        });
        final Action buy = action(() -> calls.add("second"));
        final Action outer = action(() -> {
            calls.add("outer");
            buy.run();
        });

        BuyPresenter(GuardedActionTest.RecordingApp app) {
            super(app, new EmptyScope());
        }
    }

    @Test
    public void aSecondActionWaitsForTheFirst() throws Exception {
        var p = new BuyPresenter(new GuardedActionTest.RecordingApp());

        var first = new Thread(p.slowBuy::run);
        first.start();
        assertTrue(p.firstStarted.await(5, TimeUnit.SECONDS));

        var second = new Thread(p.buy::run);
        second.start();
        second.join(200);
        assertTrue("the second action waits while the first runs", second.isAlive());

        p.releaseFirst.countDown();
        first.join(5000);
        second.join(5000);
        assertFalse(second.isAlive());
        assertEquals(List.of("first started", "first done", "second"), p.calls);
    }

    @Test
    public void tryRunAction_runsWhenNoActionHoldsTheTurn_andTellsItDidNotWhenOneDoes() throws Exception {
        var app = new GuardedActionTest.RecordingApp();
        var calls = Collections.synchronizedList(new ArrayList<String>());

        assertTrue(app.tryRunAction(() -> calls.add("free")));

        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var holding = new Thread(() -> app.runAction(() -> {
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        holding.start();
        assertTrue(started.await(5, TimeUnit.SECONDS));

        assertFalse("an action holds the turn", app.tryRunAction(() -> calls.add("busy")));

        release.countDown();
        holding.join(5000);
        assertTrue(app.tryRunAction(() -> calls.add("free again")));
        assertEquals(List.of("free", "free again"), calls);
    }

    @Test
    public void tryRunAction_insideAnAction_runsAtOnce() {
        var app = new GuardedActionTest.RecordingApp();
        var calls = new ArrayList<String>();

        app.runAction(() -> calls.add(app.tryRunAction(() -> calls.add("inner")) ? "ran" : "refused"));

        assertEquals(List.of("inner", "ran"), calls);
    }

    @Test
    public void anActionThatRunsAnotherRunsItAtOnce() {
        var p = new BuyPresenter(new GuardedActionTest.RecordingApp());

        p.outer.run();

        assertEquals(List.of("outer", "second"), p.calls);
    }

    @Test
    public void theActionsThatWait_runInTheOrderTheyArrived() throws Exception {
        var app = new GuardedActionTest.RecordingApp();
        var order = Collections.synchronizedList(new ArrayList<String>());
        var holding = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var holder = new Thread(() -> app.runAction(() -> {
            holding.countDown();
            await(release);
        }));
        holder.start();
        assertTrue(holding.await(5, TimeUnit.SECONDS));

        var waiting = new ArrayList<Thread>();
        for (var name : List.of("click", "back", "push", "timer")) {
            var t = new Thread(() -> app.runAction(() -> order.add(name)));
            t.start();
            awaitWaiting(t);
            waiting.add(t);
        }
        release.countDown();
        holder.join(5_000);
        for (var t : waiting) {
            t.join(5_000);
        }

        assertEquals(List.of("click", "back", "push", "timer"), order);
    }

    @Test
    public void anActionThatAwaits_letsTheOthersRun_andGoesOnInItsTurn() throws Exception {
        var app = new GuardedActionTest.RecordingApp();
        var calls = Collections.synchronizedList(new ArrayList<String>());
        var answer = new Answer<Boolean>();

        var asking = new Thread(() -> app.runAction(() -> {
            calls.add("asks");
            app.runAction(() -> calls.add("nested, before"));
            calls.add("answered " + app.await(answer));
            app.runAction(() -> calls.add("nested, after"));
        }));
        asking.start();
        awaitWaiting(asking);
        assertEquals(List.of("asks", "nested, before"), calls);

        var other = new Thread(() -> app.runAction(() -> calls.add("another action")));
        other.start();
        other.join(5_000);
        assertFalse("another action ran while it waited", other.isAlive());

        app.runAction(() -> {
            calls.add("the click answers");
            answer.complete(true);
            calls.add("the click ends");
        });
        asking.join(5_000);

        assertEquals(List.of("asks", "nested, before", "another action", "the click answers", "the click ends",
                "answered true", "nested, after"), calls);
    }

    @Test
    public void await_isOnlyForAnActionOutsideANavigation() {
        var app = new GuardedActionTest.RecordingApp();
        var answer = new Answer<String>();
        answer.complete("given");

        assertThrows(IllegalStateException.class, () -> app.await(answer));
        app.runAction(() -> assertEquals("given", app.await(answer)));

        app.navigation = new CubeNavigation<>(app);
        try {
            app.runAction(() -> assertThrows(IllegalStateException.class, () -> app.await(answer)));
        } finally {
            app.navigation = null;
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread()
                    .interrupt();
        }
    }

    /** Waits until the thread stops on a lock or a wait. */
    private static void awaitWaiting(Thread thread) {
        var deadline = System.nanoTime() + 2_000_000_000L;
        while (thread.getState() != Thread.State.WAITING && thread.getState() != Thread.State.BLOCKED) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError(thread + " never waited");
            }
            Thread.onSpinWait();
        }
    }
}
