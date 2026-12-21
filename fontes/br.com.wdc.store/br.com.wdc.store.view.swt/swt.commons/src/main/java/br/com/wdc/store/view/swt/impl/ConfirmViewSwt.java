package br.com.wdc.store.view.swt.impl;

import java.util.function.Supplier;

import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;

import br.com.wdc.framework.cube.ConfirmScope;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.theme.Theme;
import br.com.wdc.store.view.swt.util.I18n;

/**
 * A question, answered yes or no; closed any other way, the answer is no. It reads its scope through {@link #title}
 * and {@link #message}, which a view of a scope held elsewhere (the remote shell's) overrides.
 */
public class ConfirmViewSwt extends DialogViewSwt {

    public Supplier<ConfirmScope<Message>> scopeSupplier;
    public Runnable onYes;
    public Runnable onNo;

    public ConfirmViewSwt(SwtApp app) {
        super("confirm", app);
    }

    private ConfirmScope<Message> scope() {
        return this.scopeSupplier != null ? this.scopeSupplier.get() : null;
    }

    /** The title the scope gives; {@code null} for the view's own. */
    protected Message title() {
        var scope = this.scope();
        return scope != null ? scope.title.get() : null;
    }

    /** What is asked; {@code null} for nothing. */
    protected Message message() {
        var scope = this.scope();
        return scope != null ? scope.message.get() : null;
    }

    @Override
    protected void dismissed() {
        if (this.onNo != null) {
            this.onNo.run();
        }
    }

    @Override
    protected Button createButtons(Composite bar) {
        this.button(bar, I18n.text(StoreMessages.DIALOG_NO), this::dismissed);
        return this.button(bar, I18n.text(StoreMessages.DIALOG_YES), () -> {
            if (this.onYes != null) {
                this.onYes.run();
            }
        });
    }

    @Override
    protected String titleText() {
        var title = this.title();
        return title != null ? I18n.text(title) : I18n.text(StoreMessages.DIALOG_CONFIRM_TITLE);
    }

    @Override
    protected String messageText() {
        return I18n.text(this.message());
    }

    @Override
    protected Color accent() {
        return Theme.PRIMARY_BLUE;
    }
}
