package br.com.wdc.framework.cube;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.util.Rethrow;

final class CubeNavigation<T extends CubeApplication> {

    private static final Log LOG = Log.getLogger(CubeNavigation.class.getSimpleName());

    protected final T app;

    protected final Map<Integer, CubePresenter> curPresenterMap;

    protected final Map<Integer, CubePresenter> newPresenterMap;

    protected int reflowCount;

    private CubePlace targetPlace;

    private boolean notInterruped;

    /**
     * What the props held before this navigation, or before the first of the redirects it belongs to, changed them:
     * handed to the navigation that interrupts this one, so a failure puts back the composition from before the first.
     */
    PropJournal journal;

    /**
     * The composition was accepted: a failure from here on (a release, the history, an effect) is not undone, and what
     * changes in the props is not journaled.
     */
    private volatile boolean committed;

    /** Going back, or running the effects: an effect asked for from here on runs at once. */
    private boolean effectsDone;

    /**
     * What runs once the composition is accepted ({@link CubeApplication#afterCommit}); handed to the navigation that
     * interrupts this one, like the journal.
     */
    List<Runnable> effects = new ArrayList<>();

    /** A probe's trial ({@link UndoProbe}): everything but the commit, then undone as a failure would be. */
    boolean trial;

    /** The thread the navigation runs on: a prop changed on another one while it runs is refused. */
    final Thread thread = Thread.currentThread();

    @SuppressWarnings("unchecked")
    CubeNavigation(CubeApplication app) {
        this.reflowCount = 1;
        this.notInterruped = true;
        this.app = (T) app;
        this.curPresenterMap = app.presenterMap;
        this.newPresenterMap = new HashMap<>();
        this.journal = new PropJournal();
    }

    /**
     * Walks the path from the root down to the target place, applying the intent to each presenter.
     *
     * <p>
     * When it fails, with any {@link Throwable}, and was not interrupted, the composition from before it comes back as it
     * was, without walking the places again: the presenters it created are released (leaves first), every prop it
     * changed gets its value back and is drawn again, and the slot is given back; then the failure is thrown to the
     * caller, with what failed on the way back {@linkplain Throwable#addSuppressed suppressed} in it. No
     * {@code applyParameters} runs on the way back, so no rule that depends on data can lead elsewhere. What the
     * navigation asked to run once it is accepted ({@link CubeApplication#afterCommit}) never runs. A failure once the
     * composition was accepted (releasing what it left out, a listener, the history, an effect) reaches the caller with
     * the new composition kept: it is not undone, and the others go along with the first.
     * </p>
     */
    boolean execute(CubePlace target, CubeIntent targetIntent) {
        try {
            if (target.isUnresolved()) {
                throw new IllegalArgumentException("Cannot navigate to the unresolved place " + target);
            }

            this.targetPlace = target;
            // the intent names where the navigation goes, for every step: each presenter knows its own place
            targetIntent.setPlace(target);
            var steps = target.getPath();

            var result = true;
            var nextPresenters = new ArrayList<PresenterHolder>();

            for (int i = 0, iLast = steps.size() - 1; i <= iLast; i++) {
                var place = steps.get(i);
                var deepest = i == iLast;

                var holder = new PresenterHolder();
                holder.id = place.getId();
                holder.place = place;
                holder.deepst = deepest;

                var presenter = curPresenterMap.get(place.getId());
                if (presenter == null) {
                    presenter = newPresenterMap.get(place.getId());
                }
                if (presenter == null) {
                    var newPresenter = place.createPresenter(this.app);
                    // bound by an AbstractPresenter when it is made; bound here too for one that implements
                    // CubePresenter itself
                    newPresenter.scope()
                            .attach(this.app);
                    newPresenterMap.put(place.getId(), newPresenter);
                    holder.presenter = newPresenter;
                    holder.initialize = true;
                } else {
                    holder.presenter = presenter;
                    holder.initialize = false;
                }

                nextPresenters.add(holder);

                var goAhead = holder.presenter.applyParameters(targetIntent, holder.initialize, holder.deepst);
                if (!goAhead || !notInterruped) {
                    result = false;
                    break;
                }
            }

            if (notInterruped) {
                if (this.trial) {
                    throw new TrialEnd();
                }
                commit(nextPresenters);
            }
            return result;
        } catch (Throwable caught) {
            if (notInterruped && !committed) {
                rollback(caught);
            }
            throw Rethrow.asRuntimeException(caught);
        }
    }

    void interrupt() {
        this.notInterruped = false;
    }

    /** Whether the composition was accepted: the navigation is finishing (its listeners, its history, its effects). */
    boolean isCommitted() {
        return this.committed;
    }

    /** Whether it failed and is on its way back: what its presenters ask as they leave is no part of any composition. */
    boolean isGoingBack() {
        return this.effectsDone && !this.committed;
    }

    /**
     * Keeps {@code effect} for the commit; {@code false} when the navigation is going back or already running its
     * effects, and it should run at once.
     */
    boolean addEffect(Runnable effect) {
        if (this.effectsDone) {
            return false;
        }
        this.effects.add(effect);
        return true;
    }

    /**
     * A prop is about to change while this navigation runs: on its thread it goes to the journal; on another thread it
     * is refused, since that change would be undone with a navigation it is not part of, or interleave with it. Once the
     * composition was accepted nothing is journaled: {@code null}.
     */
    PropJournal journalFor(Scope scope) {
        if (this.committed) {
            return null;
        }
        if (Thread.currentThread() != this.thread) {
            throw new IllegalStateException("A prop of " + scope.getClass()
                    .getSimpleName()
                    + " changed on another thread while a navigation runs: change it in an action (runAction)");
        }
        return this.journal;
    }

    private void rollback(Throwable caught) {
        this.effectsDone = true;
        this.effects.clear();
        try {
            // The presenters made for the failed composition go first: what their release changes is undone too
            try {
                for (var presenterId : this.curPresenterMap.keySet()) {
                    this.newPresenterMap.remove(presenterId);
                }
                if (!this.newPresenterMap.isEmpty()) {
                    releasePresenters(this.newPresenterMap);
                }
            } catch (Throwable releaseFailed) {
                suppress(caught, releaseFailed);
            } finally {
                this.newPresenterMap.clear();
            }
            try {
                this.journal.undo();
            } catch (Throwable undoFailed) {
                suppress(caught, undoFailed);
            }
        } finally {
            try {
                // a probe's trial publishes nothing: the navigation that follows it does
                if (!this.trial) {
                    this.app.updateHistory();
                }
            } catch (Throwable historyFailed) {
                suppress(caught, historyFailed);
            } finally {
                this.app.endNavigation(this, false);
            }
        }
    }

    /**
     * The new composition takes the place of the old: the presenter map is replaced at once, the presenters left out are
     * released, the listeners are told, the history follows, and then what waited for the commit runs
     * ({@link CubeApplication#afterCommit}); the slot is given back last, so a navigation waiting for it starts only
     * after the effects. The navigation is accepted by then: nothing changed from here on is undone, and an effect an
     * effect asks for runs at once. Every step runs whatever failed before it; the first failure is thrown, the others
     * suppressed in it.
     */
    private void commit(List<PresenterHolder> nextPresenters) {
        this.committed = true;
        Throwable failure = null;
        try {
            // The final presenter map, from the accepted presenters, takes the place of the old one at once: a reader off
            // the turn finds either one whole
            var finalMap = this.app.createPresenterMap();
            for (var holder : nextPresenters) {
                finalMap.put(holder.id, holder.presenter);
            }
            // The presenters left out: the current ones off the new path, and the ones made here — or by a navigation
            // this one interrupted — that it did not keep
            var leftOut = new HashMap<Integer, CubePresenter>(this.curPresenterMap);
            leftOut.putAll(this.newPresenterMap);
            for (var holder : nextPresenters) {
                leftOut.remove(holder.id);
            }
            this.newPresenterMap.clear();
            this.app.presenterMap = finalMap;
            releasePresenters(leftOut);
        } catch (Throwable releaseFailed) {
            failure = releaseFailed;
        }
        // where the composition ended: the target, or the presenter that stopped it (goAhead = false)
        this.app.lastPlace = nextPresenters.isEmpty()
                ? this.targetPlace
                : nextPresenters.get(nextPresenters.size() - 1).place;
        this.journal.discard();
        try {
            failure = joined(failure, this.app.navigationAccepted());
            try {
                this.app.updateHistory();
            } catch (Throwable historyFailed) {
                failure = joined(failure, historyFailed);
            }
            this.effectsDone = true;
            var toRun = new ArrayList<>(this.effects);
            this.effects.clear();
            for (var effect : toRun) {
                try {
                    effect.run();
                } catch (Throwable effectFailed) {
                    failure = joined(failure, effectFailed);
                }
            }
        } finally {
            failure = joined(failure, this.app.endNavigation(this, true));
        }
        if (failure != null) {
            throw Rethrow.asRuntimeException(failure);
        }
    }

    /** {@code next} goes along with {@code first}: the first one if there was none. */
    static Throwable joined(Throwable first, Throwable next) {
        if (next == null || next == first) {
            return first;
        }
        if (first == null) {
            return next;
        }
        first.addSuppressed(next);
        return first;
    }

    private static void suppress(Throwable caught, Throwable failed) {
        if (failed != caught) {
            caught.addSuppressed(failed);
        }
    }

    private void releasePresenters(Map<Integer, CubePresenter> presenterInstanceMap) {
        var presenterIds = new ArrayList<Integer>();
        for (var presenterId : presenterInstanceMap.keySet()) {
            presenterIds.add(presenterId);
        }

        presenterIds.sort(Comparator.reverseOrder());

        for (var presenterId : presenterIds) {
            var presenter = presenterInstanceMap.remove(presenterId);
            if (presenter instanceof AbstractPresenter<?, ?> leaving) {
                // its children first, then itself
                leaving.leave();
            } else if (presenter != null) {
                try {
                    presenter.release();
                } catch (Exception caught) {
                    LOG.error("Releasing presenter: " + caught.getMessage());
                }
                this.app.presenterReleased(presenter);
            }
        }
    }

    /**
     * How a probe's trial ends: as a failure at the last moment, so that it is undone. An {@link Error}, so that the
     * guard of an action that redirects inside the navigation lets it by: it is no failure of that action.
     */
    static final class TrialEnd extends Error {

        private static final long serialVersionUID = 1L;

        TrialEnd() {
            super("the trial of an undo probe", null, false, false);
        }
    }

    private static class PresenterHolder {
        Integer id;
        CubePlace place;
        CubePresenter presenter;
        boolean initialize;
        boolean deepst;
    }
}