package br.com.wdc.framework.cube;

/**
 * A presenter with no place of its own, that takes care of a segment of its owner's screen with state of its own: a tab
 * with its own load, a card of a dashboard, a section of a settings page, a picker several screens host. Its owner — the
 * presenter of a place, or another child — makes it, and it lives while the owner keeps it:
 *
 * <ul>
 * <li>it has its own scope, events, actions and loads ({@link Delivery}), each guarded as any presenter's, and its own
 * dialogs ({@link Dialogs});</li>
 * <li>its owner shows its scope where it wants it, in a prop of its own scope ({@code scope.tab.set(child.scope)}), and
 * decides which children exist, which one is shown and in what order: that is the owner's state, which the owner's
 * {@code applyParameters} and {@code publishParameters} read and publish, handing each child its part;</li>
 * <li>it is released with its owner, its own children first, or earlier, when the owner lets it go
 * ({@link AbstractPresenter#releaseChild}); a released child runs nothing it bound, gets no answer, and its dialogs go
 * away;</li>
 * <li>one made while a navigation runs is released by that navigation's undo when the navigation fails. An owner that
 * keeps such a child in a field of its own finds it released then ({@link #isReleased()}), and makes it again;</li>
 * <li>its derived state ({@link #commitComputedState}) is asked for with its owner's, before it.</li>
 * </ul>
 *
 * <p>
 * A piece of screen with no state of its own — what the owner fills, and whose events the owner binds — needs no child:
 * it is a segment, a smaller scope held in a prop of the owner's.
 * </p>
 *
 * @param <A> the application
 * @param <O> the owner: who makes the child, and with whom it is released
 * @param <S> the child's scope
 */
public abstract class ChildPresenter<A extends CubeApplication, O extends AbstractPresenter<A, ?>, S extends Scope>
        extends AbstractPresenter<A, S> {

    /** The presenter that made this child, and with whom it is released. */
    public final O owner;

    /**
     * Makes the child under {@code owner}, with its scope. Inside a navigation, the navigation's undo releases it when
     * the navigation fails.
     *
     * @throws IllegalStateException when {@code owner} was released already
     */
    protected ChildPresenter(O owner, S scope) {
        super(owner.app, scope);
        this.owner = owner;
        owner.adopt(this);
        var journal = scope.journal();
        if (journal != null) {
            journal.childMade(this);
        }
    }
}
