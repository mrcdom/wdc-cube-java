package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.cube.FailedNavigationTest.App;
import br.com.wdc.framework.cube.FailedNavigationTest.Places;

/**
 * The application's dialogs: one on screen at a time, the others waiting; each answer in a turn of its own, to the
 * presenter that asked, once; a navigation accepted takes away what was asked before it, and one that fails asks
 * nothing.
 */
public class DialogsTest {

    private final App app = new App();

    private final List<Scope> shown = new ArrayList<>();

    private final Dialogs<String> dialogs = new Dialogs<>(app, this.shown::add);

    private final List<String> answers = new ArrayList<>();

    private AbstractPresenter<?, ?> home() {
        return (AbstractPresenter<?, ?>) app.presenterMap.get(Places.HOME.getId());
    }

    private DialogsTest atHome() {
        assertTrue(app.flip(Places.HOME, app.newIntent()));
        return this;
    }

    @SuppressWarnings("unchecked")
    private ConfirmScope<String> confirmOnScreen() {
        return (ConfirmScope<String>) dialogs.current();
    }

    @Test
    public void oneDialogIsOnScreen_theOthersWait_inTheOrderAsked() {
        atHome();
        dialogs.confirm(home(), "first?", yes -> answers.add("first " + yes));
        dialogs.alert(home(), AlertSeverity.SUCCESS, "second", null, () -> answers.add("second closed"));

        assertEquals(1, shown.size());
        assertEquals("first?", confirmOnScreen().message.get());
        assertEquals(2, dialogs.size());

        confirmOnScreen().onYes.run();

        assertEquals(List.of("first true"), answers);
        @SuppressWarnings("unchecked")
        var alert = (AlertScope<String>) dialogs.current();
        assertSame(shown.get(1), alert);
        assertEquals(AlertSeverity.SUCCESS, alert.severity.get());

        alert.onClose.run();

        assertEquals(List.of("first true", "second closed"), answers);
        assertNull(dialogs.current());
        assertNull(shown.get(2));
    }

    @Test
    public void anAnswerCountsOnce() {
        atHome();
        dialogs.confirm(home(), "remove?", yes -> answers.add("remove " + yes));
        var asked = confirmOnScreen();

        asked.onNo.run();
        asked.onYes.run();
        asked.onNo.run();

        assertEquals(List.of("remove false"), answers);
    }

    @Test
    public void anAnswerToADialogNoLongerShown_orOfAReleasedOwner_republishesTheAddress() {
        atHome();
        dialogs.confirm(home(), "remove?", yes -> answers.add("remove " + yes));
        var asked = confirmOnScreen();
        asked.onNo.run();

        var updates = app.historyUpdates;
        asked.onYes.run();
        assertTrue("a stale answer republishes the address", app.historyUpdates > updates);

        dialogs.confirm(home(), "keep?", yes -> answers.add("keep " + yes));
        var kept = confirmOnScreen();
        app.release();
        updates = app.historyUpdates;
        kept.onYes.run();
        assertTrue("an answer to a released owner republishes the address", app.historyUpdates > updates);
        assertEquals(List.of("remove false"), answers);
    }

    @Test
    public void theDialogLeavesBeforeItsAnswer_whichMayAskAgain() {
        atHome();
        dialogs.confirm(home(), "sure?", yes -> {
            answers.add("on screen: " + dialogs.current());
            dialogs.confirm(home(), "really sure?", again -> answers.add("again " + again));
        });

        confirmOnScreen().onYes.run();
        assertEquals("really sure?", confirmOnScreen().message.get());
        confirmOnScreen().onYes.run();

        assertEquals(List.of("on screen: null", "again true"), answers);
    }

    @Test
    public void aNavigationAccepted_takesAwayWhatWasAskedBefore_unanswered() {
        atHome();
        dialogs.confirm(home(), "first?", yes -> answers.add("first " + yes));
        dialogs.confirm(home(), "second?", yes -> answers.add("second " + yes));
        var asked = confirmOnScreen();

        // the home stays under the detail: the user still went somewhere else
        assertTrue(app.flip(Places.DETAIL, app.newIntent()));

        assertNull(dialogs.current());
        assertEquals(0, dialogs.size());
        asked.onYes.run();
        assertEquals(List.of(), answers);
    }

    @Test
    public void aDialogAskedInsideANavigation_comesOnceItIsAccepted_andOneThatFailsAsksNothing() {
        atHome();
        app.onApply = name -> {
            if (name.equals("detail")) {
                dialogs.alert(home(), AlertSeverity.INFO, "inside");
                assertNull("asked before the commit", dialogs.current());
            }
        };
        app.detailFailures = 1;

        assertThrows(IllegalStateException.class, () -> app.flip(Places.DETAIL, app.newIntent()));
        assertNull(dialogs.current());
        assertEquals(List.of(), shown);

        assertTrue(app.flip(Places.DETAIL, app.newIntent()));
        @SuppressWarnings("unchecked")
        var alert = (AlertScope<String>) dialogs.current();
        assertEquals("inside", alert.message.get());
        assertEquals(1, dialogs.size());
    }

    @Test
    public void aReleasedPresenter_getsNoAnswer() {
        atHome();
        var home = home();
        dialogs.confirm(home, "keep?", yes -> answers.add("keep " + yes));
        var asked = confirmOnScreen();

        app.release();
        asked.onYes.run();

        assertEquals(List.of(), answers);
        assertNull(dialogs.current());
    }

    @Test
    public void aFailingAnswer_reachesThePresenter_andTheNextDialogStillComes() {
        atHome();
        dialogs.confirm(home(), "fail?", yes -> {
            throw new IllegalStateException("the answer failed");
        });
        dialogs.alert(home(), AlertSeverity.ERROR, "next");

        var updates = app.historyUpdates;
        confirmOnScreen().onYes.run();

        assertTrue("the address is republished", app.historyUpdates > updates);
        @SuppressWarnings("unchecked")
        var alert = (AlertScope<String>) dialogs.current();
        assertEquals("next", alert.message.get());
    }

    @Test
    public void aPresenterReleased_takesItsDialogsAwayUnanswered_andTheNextOneOfAnotherOwnerComes() {
        atHome();
        var other = new AbstractCubePresenter<FailedNavigationTest.App, EmptyScope>(app, new EmptyScope()) {
        };
        var home = home();
        dialogs.confirm(home, "keep?", yes -> answers.add("keep " + yes));
        dialogs.alert(home, AlertSeverity.INFO, "home's notice");
        dialogs.alert(other, AlertSeverity.INFO, "other's notice", null, () -> answers.add("other closed"));
        var asked = confirmOnScreen();

        home.markReleased();
        app.presenterReleased((CubePresenter) home);

        @SuppressWarnings("unchecked")
        var alert = (AlertScope<String>) dialogs.current();
        assertEquals("other's notice", alert.message.get());
        assertEquals(1, dialogs.size());
        asked.onYes.run();
        assertEquals("the released presenter's dialog is gone unanswered", List.of(), answers);

        alert.onClose.run();
        assertEquals(List.of("other closed"), answers);
    }

    @Test
    public void aPresenterReleasedByANavigation_takesItsDialogsAway() {
        atHome();
        dialogs.confirm(home(), "first?", yes -> answers.add("first " + yes));

        assertTrue(app.flip(Places.DETAIL, app.newIntent()));

        assertNull(dialogs.current());
        assertEquals(0, dialogs.size());
        assertEquals(List.of(), answers);
    }

    @Test
    public void aDialogThatCannotComeUp_isTheApplicationsUnexpectedError_emptiesTheQueue_andTheAnswerStillArrives() {
        atHome();
        var failing = new boolean[1];
        var onScreen = new Scope[1];
        var dialogs = new Dialogs<String>(app, scope -> {
            if (failing[0]) {
                throw new IllegalStateException("show failed");
            }
            onScreen[0] = scope;
        });
        dialogs.confirm(home(), "first?", yes -> answers.add("first " + yes));
        dialogs.confirm(home(), "second?", yes -> answers.add("second " + yes));
        failing[0] = true;

        ((ConfirmScope<?>) onScreen[0]).onYes.run();

        assertEquals(List.of("show failed"), app.alerts);
        assertEquals(List.of("first true"), answers);
        assertEquals(0, dialogs.size());
        // the queue starts again: the next question is the one on screen
        failing[0] = false;
        dialogs.confirm(home(), "third?", yes -> answers.add("third " + yes));
        ((ConfirmScope<?>) onScreen[0]).onNo.run();
        assertEquals(List.of("first true", "third false"), answers);
    }
}
