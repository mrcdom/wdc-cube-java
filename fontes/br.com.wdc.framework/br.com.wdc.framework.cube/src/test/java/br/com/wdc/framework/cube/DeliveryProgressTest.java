package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

import br.com.wdc.framework.commons.concurrent.ProgressSink;

/** A delivery whose call reports how far it got ({@link Delivery#reporting}). */
public class DeliveryProgressTest {

    static class ImportPresenter extends AbstractCubePresenter<DeliveryTest.HeldApp, EmptyScope> {
        final List<String> shown = new ArrayList<>();
        final Delivery.Reporting<String, Integer> load = this.<String> delivery(this::imported, this::importFailed)
                .reporting(this::importProgressed);

        ImportPresenter(DeliveryTest.HeldApp app) {
            super(app, new EmptyScope());
        }

        void start(Delivery.Call<String, Integer> call) {
            app.runAction(() -> load.start(call));
        }

        private void imported(String summary) {
            shown.add(summary);
        }

        private void importFailed(Exception failure) {
            shown.add("failed: " + failure.getMessage());
        }

        private void importProgressed(Integer rows) {
            shown.add(rows + " rows");
        }
    }

    /** Runs the held call at {@code index}: the delivery's call, or a turn that applies a report. */
    private static void run(DeliveryTest.HeldApp app, int index) {
        app.held.get(index).run();
    }

    @Test
    public void reports_areAppliedInTheirTurns_inOrder_beforeTheAnswer() {
        var app = new DeliveryTest.HeldApp();
        var p = new ImportPresenter(app);
        var progress = new AtomicReference<Delivery.Progress<Integer>>();
        p.start(sink -> {
            progress.set(sink);
            sink.report(100);
            return "done";
        });
        run(app, 0); // the call: reports 100, answers
        // held: [call, report turn]; the answer was dispatched at once, the report waits for its own turn
        assertEquals("The report's turn came after the answer: nothing after the answer", List.of("done"), p.shown);
        run(app, 1);
        assertEquals(List.of("done"), p.shown);
        assertFalse("answered: no longer wanted", progress.get().wanted());
    }

    /** Refuses to start the next call off the turn, once. */
    static class RefusingApp extends DeliveryTest.HeldApp {
        boolean refuseNext;

        @Override
        protected void startOffTurn(Runnable call) {
            if (refuseNext) {
                refuseNext = false;
                throw new IllegalStateException("no thread to run it");
            }
            super.startOffTurn(call);
        }
    }

    @Test
    public void aReportThatCouldNotBeScheduled_leavesTheNextOneFreeToBe() {
        var app = new RefusingApp();
        var p = new ImportPresenter(app);
        var reported = new AtomicReference<Throwable>();
        p.start(sink -> {
            app.refuseNext = true;
            try {
                sink.report(100);
            } catch (IllegalStateException refused) {
                reported.set(refused);
            }
            sink.report(200);
            app.held.get(1).run();
            return "done";
        });
        run(app, 0);

        assertEquals("no thread to run it", reported.get().getMessage());
        assertEquals(List.of("200 rows", "done"), p.shown);
    }

    @Test
    public void aReport_isApplied_whileTheCallRuns() {
        var app = new DeliveryTest.HeldApp();
        var p = new ImportPresenter(app);
        var progress = new AtomicReference<Delivery.Progress<Integer>>();
        var answer = new AtomicReference<String>();
        p.start(sink -> {
            progress.set(sink);
            sink.report(100);
            app.held.get(1).run(); // the report's turn comes while the call still runs
            sink.report(200);
            app.held.get(2).run();
            return answer.get();
        });
        answer.set("5 rows refused");
        run(app, 0);
        assertEquals(List.of("100 rows", "200 rows", "5 rows refused"), p.shown);
        assertEquals("The counted delivery was pending until its answer only", 0, app.deliveriesPending());
    }

    @Test
    public void theProgress_isTheSinkAnActionReportsTo_turnedByFrom() {
        var app = new DeliveryTest.HeldApp();
        var p = new ImportPresenter(app);
        var action = new AtomicReference<ProgressSink<String>>();
        p.start(sink -> {
            // what a runner gets: the action reports its own values, and the presenter shows its own
            action.set(sink.from(Integer::valueOf));
            action.get().report("100");
            app.held.get(1).run();
            assertTrue("wanted while the delivery's call is", action.get().wanted());
            return "done";
        });
        run(app, 0);
        assertEquals(List.of("100 rows", "done"), p.shown);
        assertFalse("answered: the action is no longer wanted either", action.get().wanted());
    }

    @Test
    public void reportsBeforeTheirTurn_areMerged_theNewestWins() {
        var app = new DeliveryTest.HeldApp();
        var p = new ImportPresenter(app);
        p.start(sink -> {
            sink.report(100);
            sink.report(200);
            sink.report(300);
            assertEquals("One turn for the three reports", 2, app.held.size());
            app.held.get(1).run();
            sink.report(400);
            app.held.get(2).run();
            return "done";
        });
        run(app, 0);
        assertEquals(List.of("300 rows", "400 rows", "done"), p.shown);
    }

    @Test
    public void aLaterStart_makesTheEarlierCallUnwanted_andItsReportsAreNotApplied() {
        var app = new DeliveryTest.HeldApp();
        var p = new ImportPresenter(app);
        var first = new AtomicReference<Delivery.Progress<Integer>>();
        p.start(sink -> {
            first.set(sink);
            sink.report(1);
            return "first";
        });
        p.start(sink -> "second");
        run(app, 0); // the first call: its report and its answer are stale
        assertFalse(first.get().wanted());
        assertEquals("A stale call reports nothing", 2, app.held.size());
        run(app, 1);
        assertEquals(List.of("second"), p.shown);
    }

    @Test
    public void aReportWhoseTurnComesAfterALaterStart_isNotApplied() {
        var app = new DeliveryTest.HeldApp();
        var p = new ImportPresenter(app);
        p.start(sink -> {
            sink.report(1);
            p.start(again -> "second");
            return "first";
        });
        run(app, 0); // held: [first call, report turn, second call]
        run(app, 1);
        run(app, 2);
        assertEquals(List.of("second"), p.shown);
    }

    @Test
    public void cancel_isVisibleToTheCall_andNothingIsApplied() {
        var app = new DeliveryTest.HeldApp();
        var p = new ImportPresenter(app);
        var wantedAfterCancel = new AtomicReference<Boolean>();
        p.start(sink -> {
            assertTrue(sink.wanted());
            sink.report(1);
            p.load.cancel();
            wantedAfterCancel.set(sink.wanted());
            return "done";
        });
        run(app, 0);
        run(app, 1);
        assertEquals(Boolean.FALSE, wantedAfterCancel.get());
        assertEquals(List.of(), p.shown);
        assertEquals(0, app.deliveriesPending());
    }

    @Test
    public void aReleasedPresenter_getsNoReport_andTheCallSeesIt() {
        var app = new DeliveryTest.HeldApp();
        var p = new ImportPresenter(app);
        var wantedAfterRelease = new AtomicReference<Boolean>();
        p.start(sink -> {
            sink.report(1);
            p.markReleased();
            wantedAfterRelease.set(sink.wanted());
            return "done";
        });
        run(app, 0);
        run(app, 1);
        assertEquals(Boolean.FALSE, wantedAfterRelease.get());
        assertEquals(List.of(), p.shown);
    }

    @Test
    public void aComplementaryReportingLoad_isNotCounted() {
        var app = new DeliveryTest.HeldApp();
        var shown = new ArrayList<String>();
        class Completing extends AbstractCubePresenter<DeliveryTest.HeldApp, EmptyScope> {
            final Delivery.Reporting<String, Integer> extra = this.<String> delivery(shown::add)
                    .<Integer> reporting(rows -> shown.add(rows + " rows"))
                    .complementary();

            Completing(DeliveryTest.HeldApp held) {
                super(held, new EmptyScope());
            }
        }
        var p = new Completing(app);
        app.runAction(() -> p.extra.start(sink -> {
            sink.report(7);
            app.held.get(1).run();
            return "extra";
        }));
        assertEquals("the screen does not wait for it", 0, app.deliveriesPending());
        run(app, 0);
        assertEquals(List.of("7 rows", "extra"), shown);
        assertEquals(0, app.settled);
    }

    @Test
    public void aCountedReportingLoad_isPendingUntilItsAnswer_notUntilItsReports() {
        var app = new DeliveryTest.HeldApp();
        var p = new ImportPresenter(app);
        var pendingAfterReport = new AtomicReference<Integer>();
        p.start(sink -> {
            sink.report(1);
            app.held.get(1).run();
            pendingAfterReport.set(app.deliveriesPending());
            return "done";
        });
        assertEquals(1, app.deliveriesPending());
        run(app, 0);
        assertEquals("A report settles nothing", Integer.valueOf(1), pendingAfterReport.get());
        assertEquals(0, app.deliveriesPending());
        assertEquals(1, app.settled);
        assertEquals(List.of("1 rows", "done"), p.shown);
    }

    @Test
    public void aReportHandlerThatFails_goesToTheApplication_asAnActionsFailure() {
        var theApp = new DeliveryTest.HeldApp();
        class Failing extends AbstractCubePresenter<DeliveryTest.HeldApp, EmptyScope> {
            final Delivery.Reporting<String, Integer> load = this.<String> delivery(value -> {
            }).<Integer> reporting(rows -> {
                throw new IllegalStateException("bad report");
            });

            Failing() {
                super(theApp, new EmptyScope());
            }
        }
        var p = new Failing();
        theApp.runAction(() -> p.load.start(sink -> {
            sink.report(1);
            theApp.held.get(1).run();
            return "done";
        }));
        run(theApp, 0);
        assertEquals(1, theApp.failures.size());
    }
}
