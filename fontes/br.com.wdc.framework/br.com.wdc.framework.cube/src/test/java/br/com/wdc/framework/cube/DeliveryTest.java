package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.junit.Test;

public class DeliveryTest {

    /** Holds each call until the test runs it, in the order the test chooses. */
    static class HeldApp extends GuardedActionTest.RecordingApp {
        final List<Runnable> held = new ArrayList<>();
        int settled;

        HeldApp() {
            this(CubePlaceTest.Tree.ALL);
        }

        HeldApp(List<CubePlace> places) {
            super(places);
        }

        @Override
        protected void startOffTurn(Runnable call) {
            held.add(call);
        }

        @Override
        protected void deliveriesSettled() {
            settled++;
        }
    }

    static class PagePresenter extends AbstractCubePresenter<HeldApp, EmptyScope> {
        final List<String> shown = new ArrayList<>();
        final Delivery<String> page = delivery(shown::add, failure -> shown.add("failed: " + failure.getMessage()));

        PagePresenter(HeldApp app) {
            super(app, new EmptyScope());
        }

        void ask(String answer) {
            app.runAction(() -> page.start(() -> answer));
        }
    }

    @Test
    public void theAnswerComesInATurnOfItsOwn_guarded_andTheCountFollowsIt() {
        var app = new HeldApp();
        var p = new PagePresenter(app);

        p.ask("page 1");
        assertEquals("Started, not answered", 1, app.deliveriesPending());
        assertEquals(List.of(), p.shown);

        app.held.get(0).run();
        assertEquals(List.of("page 1"), p.shown);
        assertEquals(0, app.deliveriesPending());
        assertEquals(1, app.settled);
        assertEquals("An answer republishes the address, as an action does", 1, app.historyUpdates);
    }

    @Test
    public void aComplementaryLoad_isNotCounted_andIsAnswered() {
        var app = new HeldApp();
        var shown = new ArrayList<String>();
        class Completing extends AbstractCubePresenter<HeldApp, EmptyScope> {
            final Delivery<String> extra = this.<String> delivery(value -> shown.add(value), failure -> shown.add("failed"))
                    .complementary();

            Completing(HeldApp held) {
                super(held, new EmptyScope());
            }
        }
        var p = new Completing(app);
        app.runAction(() -> p.extra.start(() -> "extra"));
        assertEquals(1, app.held.size());
        assertEquals("the screen does not wait for it", 0, app.deliveriesPending());

        app.held.get(0).run();
        assertEquals(List.of("extra"), shown);
        assertEquals(0, app.deliveriesPending());
        assertEquals("nothing was announced, so nothing settles", 0, app.settled);
    }

    @Test
    public void onlyTheLastStartsAnswerIsApplied() {
        var app = new HeldApp();
        var p = new PagePresenter(app);
        p.ask("page 1");
        p.ask("page 2");
        assertEquals(2, app.deliveriesPending());

        app.held.get(1).run();
        app.held.get(0).run();
        assertEquals("The page asked last, not the one that came last", List.of("page 2"), p.shown);
        assertEquals(0, app.deliveriesPending());
        assertEquals(1, app.settled);
    }

    @Test
    public void aCancelledStart_isNotApplied() {
        var app = new HeldApp();
        var p = new PagePresenter(app);
        p.ask("page 1");
        p.page.cancel();
        app.held.get(0).run();
        assertEquals(List.of(), p.shown);
        assertEquals(0, app.deliveriesPending());
    }

    // :: Inside a navigation

    /** What the page does when a navigation reaches it, and whether that navigation then fails. */
    static final class TravelingApp extends HeldApp {
        Consumer<PagePresenter> onApply = page -> { };
        boolean fails;

        TravelingApp() {
            super(List.of(PAGE));
        }

        PagePresenter page() {
            return (PagePresenter) this.presenterMap.get(PAGE.getId());
        }

        void go(Consumer<PagePresenter> onApply) {
            this.onApply = onApply;
            this.fails = false;
            assertTrue(this.flip(PAGE, new CubeIntent()));
        }

        void failToGo(Consumer<PagePresenter> onApply) {
            this.onApply = onApply;
            this.fails = true;
            assertThrows(IllegalStateException.class, () -> this.flip(PAGE, new CubeIntent()));
        }
    }

    static final class TraveledPage extends PagePresenter {

        TraveledPage(TravelingApp app) {
            super(app);
        }

        @Override
        public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
            var traveling = (TravelingApp) this.app;
            traveling.onApply.accept(this);
            if (traveling.fails) {
                throw new IllegalStateException("the navigation failed");
            }
            return true;
        }
    }

    static final CubePlace PAGE = CubePlace.root("delivery-page", TraveledPage::new);

    private static TravelingApp appWithALoadOnItsWay() {
        var app = new TravelingApp();
        app.go(page -> { });
        app.page().ask("page 2");
        return app;
    }

    @Test
    public void aFailedNavigationThatStartsTheSameDelivery_leavesTheLoadOnItsWay() {
        var app = appWithALoadOnItsWay();

        app.failToGo(page -> page.page.start(() -> "page 3"));
        assertEquals("the failed navigation started nothing", 1, app.held.size());
        app.held.get(0).run();

        assertEquals(List.of("page 2"), app.page().shown);
        assertEquals(0, app.deliveriesPending());
    }

    @Test
    public void aFailedNavigationThatCancelsTheDelivery_leavesTheLoadOnItsWay() {
        var app = appWithALoadOnItsWay();

        app.failToGo(page -> page.page.cancel());
        app.held.get(0).run();

        assertEquals(List.of("page 2"), app.page().shown);
    }

    @Test
    public void anAcceptedNavigationThatStartsTheSameDelivery_makesTheLoadOnItsWayStale() {
        var app = appWithALoadOnItsWay();

        app.failToGo(page -> page.page.start(() -> "page 3"));
        app.go(page -> page.page.start(() -> "page 4"));
        app.held.get(0).run();
        assertEquals(List.of(), app.page().shown);
        app.held.get(1).run();

        assertEquals(List.of("page 4"), app.page().shown);
    }

    @Test
    public void anAcceptedNavigationThatCancelsTheDelivery_makesTheLoadOnItsWayStale() {
        var app = appWithALoadOnItsWay();

        app.go(page -> page.page.cancel());
        app.held.get(0).run();

        assertEquals(List.of(), app.page().shown);
    }

    /** A piece of the page that gives up the page's load, and asks for another, when it leaves. */
    static final class LeavingPart extends ChildPresenter<HeldApp, PagePresenter, EmptyScope> {
        private final PagePresenter page;

        LeavingPart(PagePresenter page) {
            super(page, new EmptyScope());
            this.page = page;
        }

        @Override
        public void release() {
            page.page.cancel();
            page.page.start(() -> "what the part left");
        }
    }

    @Test
    public void whatAFailedNavigationMade_givesUpNoLoad_norStartsOne_asItLeaves() {
        var app = appWithALoadOnItsWay();

        app.failToGo(LeavingPart::new);
        assertEquals("nothing started on the way back", 1, app.held.size());
        app.held.get(0).run();

        assertEquals(List.of("page 2"), app.page().shown);
        assertEquals(0, app.deliveriesPending());
    }

    @Test
    public void ofSeveralStartsInOneNavigation_onlyTheLastRuns_andNoneWhenACancelFollows() {
        var app = new TravelingApp();

        app.go(page -> {
            page.page.start(() -> "page 1");
            page.page.start(() -> "page 2");
        });
        assertEquals("one call, for the page asked last", 1, app.held.size());
        app.held.get(0).run();
        assertEquals(List.of("page 2"), app.page().shown);

        app.go(page -> {
            page.page.start(() -> "page 3");
            page.page.cancel();
        });
        assertEquals("given up before it started", 1, app.held.size());
        assertEquals(0, app.deliveriesPending());
    }

    @Test
    public void aReleasedPresenter_getsNoAnswer() {
        var app = new HeldApp();
        var p = new PagePresenter(app);
        p.ask("page 1");
        p.markReleased();
        app.held.get(0).run();
        assertEquals(List.of(), p.shown);
        assertEquals(0, app.deliveriesPending());
    }

    @Test
    public void aFailedCall_goesToFailed_andWhatFailedDoesNotHandle_toTheApplication() {
        var theApp = new HeldApp();
        var shown = new ArrayList<String>();
        class Failing extends AbstractCubePresenter<HeldApp, EmptyScope> {
            final Delivery<String> load = delivery(shown::add, failure -> {
                throw new IllegalStateException("not handled");
            });

            Failing() {
                super(theApp, new EmptyScope());
            }
        }
        var p = new Failing();
        theApp.runAction(() -> p.load.start(() -> {
            throw new java.io.IOException("offline");
        }));
        theApp.held.get(0).run();
        assertEquals(List.of(), shown);
        assertEquals(1, theApp.failures.size());
        assertEquals("not handled", theApp.failures.get(0).getMessage());
        assertEquals(0, theApp.deliveriesPending());
    }

    @Test
    public void theScreenKeepsAnswering_whileTheCallRuns() throws Exception {
        var theApp = new GuardedActionTest.RecordingApp();
        var inCall = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var answered = new CountDownLatch(1);
        var shown = new ArrayList<String>();
        class Slow extends AbstractCubePresenter<GuardedActionTest.RecordingApp, EmptyScope> {
            final Delivery<String> load = delivery(value -> {
                shown.add(value);
                answered.countDown();
            }, failure -> { });

            Slow() {
                super(theApp, new EmptyScope());
            }
        }
        var p = new Slow();
        theApp.runAction(() -> p.load.start(() -> {
            inCall.countDown();
            release.await();
            return "loaded";
        }));
        assertTrue(inCall.await(5, TimeUnit.SECONDS));
        // another action runs while the call waits
        theApp.runAction(() -> shown.add("clicked"));
        release.countDown();
        assertTrue(answered.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("clicked", "loaded"), shown);
    }

    @Test
    public void atMostSoManyCallsRunAtOnce() throws Exception {
        var theApp = new GuardedActionTest.RecordingApp();
        var running = new AtomicInteger();
        var most = new AtomicInteger();
        int calls = CubeApplication.MAX_DELIVERIES_RUNNING * 3;
        var done = new CountDownLatch(calls);
        class Many extends AbstractCubePresenter<GuardedActionTest.RecordingApp, EmptyScope> {
            Many() {
                super(theApp, new EmptyScope());
            }

            void startOne() {
                delivery(value -> done.countDown(), failure -> done.countDown()).start(() -> {
                    most.accumulateAndGet(running.incrementAndGet(), Math::max);
                    Thread.sleep(20);
                    running.decrementAndGet();
                    return "x";
                });
            }
        }
        var p = new Many();
        theApp.runAction(() -> {
            for (int i = 0; i < calls; i++) {
                p.startOne();
            }
        });
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertTrue("at most " + CubeApplication.MAX_DELIVERIES_RUNNING + ", saw " + most.get(),
                most.get() <= CubeApplication.MAX_DELIVERIES_RUNNING);
        // An answer is counted down inside it, and its delivery settles right after it: wait for the last to settle.
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (theApp.deliveriesPending() != 0 && System.nanoTime() < until) {
            Thread.sleep(1);
        }
        assertEquals(0, theApp.deliveriesPending());
    }

    @Test
    public void aDeliveryWithoutFailed_takesItsFailureToOnActionFailure_andWithFailed_onlyItRuns() {
        var app = new HeldApp();
        var shown = new ArrayList<String>();
        class Loading extends AbstractCubePresenter<HeldApp, EmptyScope> {
            final Delivery<String> plain = delivery(shown::add);
            final Delivery<String> handled = delivery(shown::add, failure -> shown.add("handled"));

            Loading(HeldApp held) {
                super(held, new EmptyScope());
            }
        }
        var p = new Loading(app);
        app.runAction(() -> p.plain.start(() -> {
            throw new IllegalStateException("plain");
        }));
        app.held.get(0).run();
        assertEquals("the failure reaches the presenter's onActionFailure, and its alert", 1, app.failures.size());
        assertEquals("plain", app.failures.get(0).getMessage());

        app.runAction(() -> p.handled.start(() -> {
            throw new IllegalStateException("handled");
        }));
        app.held.get(1).run();
        assertEquals(List.of("handled"), shown);
        assertEquals("with failed given, only it runs", 1, app.failures.size());
    }

    @Test
    public void releasingTheApplication_interruptsTheCallsRunning_runsNoneWaiting_andAppliesNoAnswer() throws Exception {
        var theApp = new GuardedActionTest.RecordingApp();
        int running = CubeApplication.MAX_DELIVERIES_RUNNING;
        var inCall = new CountDownLatch(running);
        var interrupted = new CountDownLatch(running);
        var never = new CountDownLatch(1);
        var started = new AtomicInteger();
        var shown = new ArrayList<String>();
        class Waiting extends AbstractCubePresenter<GuardedActionTest.RecordingApp, EmptyScope> {
            Waiting() {
                super(theApp, new EmptyScope());
            }

            void startOne() {
                this.<String> delivery(shown::add, failure -> shown.add("failed")).start(() -> {
                    started.incrementAndGet();
                    inCall.countDown();
                    try {
                        never.await();
                    } catch (InterruptedException e) {
                        interrupted.countDown();
                        throw e;
                    }
                    return "loaded";
                });
            }
        }
        var p = new Waiting();
        theApp.runAction(() -> {
            for (int i = 0; i <= running; i++) {
                p.startOne();
            }
        });
        assertTrue(inCall.await(5, TimeUnit.SECONDS));

        theApp.release();

        assertTrue("the calls running are interrupted", interrupted.await(5, TimeUnit.SECONDS));
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (theApp.deliveriesPending() != 0 && System.nanoTime() < until) {
            Thread.sleep(1);
        }
        assertEquals(0, theApp.deliveriesPending());
        assertEquals("the one waiting for a slot never runs", running, started.get());
        assertEquals("no answer is applied, not even a failure", List.of(), shown);
    }

    @Test
    public void aCallTheHostNeverStarted_isSettledByTheRelease() {
        var app = new HeldApp();
        var p = new PagePresenter(app);
        p.ask("page 1");
        assertEquals(1, app.deliveriesPending());

        app.release();

        assertEquals("the release settles what no thread will", 0, app.deliveriesPending());
        assertEquals(1, app.settled);
        assertEquals(List.of(), p.shown);
    }

    @Test
    public void aDeliveryAfterTheRelease_startsNothing_isNotCounted_andSettlesNothing() {
        var app = new HeldApp();
        app.release();
        var answered = new ArrayList<String>();

        app.deliver(() -> "late", (value, failure) -> answered.add(value), true);
        app.deliver(() -> "late", (value, failure) -> answered.add(value), false);

        assertEquals("no call is started", List.of(), app.held);
        assertEquals(0, app.deliveriesPending());
        assertEquals("no settle runs after the release", 0, app.settled);
        assertEquals(List.of(), answered);
    }

    @Test
    public void aPooledThread_takesNoInterruptionOfTheReleaseToItsNextTask() throws Exception {
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var theApp = new GuardedActionTest.RecordingApp() {
                @Override
                protected void startOffTurn(Runnable call) {
                    pool.execute(call);
                }
            };
            var inCall = new CountDownLatch(1);
            var leave = new java.util.concurrent.atomic.AtomicBoolean();
            class Busy extends AbstractCubePresenter<GuardedActionTest.RecordingApp, EmptyScope> {
                final Delivery<String> load = delivery(value -> {
                }, failure -> {
                });

                Busy() {
                    super(theApp, new EmptyScope());
                }
            }
            var p = new Busy();
            theApp.runAction(() -> p.load.start(() -> {
                inCall.countDown();
                while (!leave.get()) {
                    Thread.onSpinWait();
                }
                return "done";
            }));
            assertTrue(inCall.await(5, TimeUnit.SECONDS));

            theApp.release();
            leave.set(true);

            var next = pool.submit(() -> Thread.currentThread().isInterrupted());
            assertEquals("the next task of the same thread is not interrupted", Boolean.FALSE,
                    next.get(5, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }
}
