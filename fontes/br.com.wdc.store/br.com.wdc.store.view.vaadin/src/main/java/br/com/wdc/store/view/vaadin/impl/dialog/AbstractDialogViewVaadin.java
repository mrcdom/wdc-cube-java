package br.com.wdc.store.view.vaadin.impl.dialog;

import java.util.concurrent.atomic.AtomicLong;

import com.vaadin.flow.component.dialog.Dialog;

import br.com.wdc.framework.cube.Scope;
import br.com.wdc.store.view.vaadin.AbstractViewVaadin;
import br.com.wdc.store.view.vaadin.StoreVaadinApplication;

/**
 * The view of an application dialog: a modal {@link Dialog}, which the root view opens over the content while its
 * scope is the root's {@code dialog}. Closed any way but its buttons (Escape, a click outside), it tells its scope
 * through {@link #dismissed()}, and stays open until the scope leaves the root; released, it closes.
 */
public abstract class AbstractDialogViewVaadin<S extends Scope> extends AbstractViewVaadin<S> {

    /** Each dialog view is a view of its own in the redraw cycle, which tells views apart by id. */
    private static final AtomicLong SEQ = new AtomicLong();

    protected boolean notRendered = true;

    protected AbstractDialogViewVaadin(String name, StoreVaadinApplication app, S scope) {
        super(name + "-" + SEQ.incrementAndGet(), app, scope, null);
        this.element = this.newDialog();
    }

    /** The dialog this view draws into. */
    public Dialog dialog() {
        return (Dialog) this.element;
    }

    /** Opens the dialog, if it is not open already. */
    public void open() {
        var dialog = this.dialog();
        if (!dialog.isOpened()) {
            dialog.open();
        }
    }

    @Override
    public void recreate() {
        this.element = this.newDialog();
        this.notRendered = true;
    }

    @Override
    protected void onRelease() {
        var dialog = this.dialog();
        dialog.close();
        dialog.getElement().removeFromParent();
    }

    /** Closed by Escape or a click outside: the scope's answer for that. */
    protected abstract void dismissed();

    private Dialog newDialog() {
        var dialog = new Dialog();
        dialog.setModal(true);
        dialog.setDraggable(false);
        dialog.setResizable(false);
        dialog.setCloseOnEsc(true);
        dialog.setCloseOnOutsideClick(true);
        dialog.setMaxWidth("480px");
        dialog.addClassName("store-dialog");
        // The dialog stays open: it closes when its scope leaves the root
        dialog.addDialogCloseActionListener(e -> safeAction("Dismiss dialog", this::dismissed));
        return dialog;
    }
}
