package br.com.wdc.store.view.swt.impl;

import java.util.function.Supplier;

import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;

import br.com.wdc.framework.cube.AlertScope;
import br.com.wdc.framework.cube.AlertSeverity;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.theme.Theme;
import br.com.wdc.store.view.swt.util.I18n;

/**
 * A notice, closed with its button or any other way; its severity picks its title and colour. It reads its scope
 * through {@link #severity}, {@link #title} and {@link #message}, which a view of a scope held elsewhere (the remote
 * shell's) overrides.
 */
public class AlertViewSwt extends DialogViewSwt {

    public Supplier<AlertScope<Message>> scopeSupplier;
    public Runnable onClose;

    public AlertViewSwt(SwtApp app) {
        super("alert", app);
    }

    private AlertScope<Message> scope() {
        return this.scopeSupplier != null ? this.scopeSupplier.get() : null;
    }

    /** How it reads; {@code null} reads as {@link AlertSeverity#INFO}. */
    protected AlertSeverity severity() {
        var scope = this.scope();
        return scope != null ? scope.severity.get() : null;
    }

    /** The title the scope gives; {@code null} for the view's own, by the severity. */
    protected Message title() {
        var scope = this.scope();
        return scope != null ? scope.title.get() : null;
    }

    /** What it says; {@code null} for nothing. */
    protected Message message() {
        var scope = this.scope();
        return scope != null ? scope.message.get() : null;
    }

    private AlertSeverity shownSeverity() {
        var severity = this.severity();
        return severity != null ? severity : AlertSeverity.INFO;
    }

    @Override
    protected void dismissed() {
        if (this.onClose != null) {
            this.onClose.run();
        }
    }

    @Override
    protected Button createButtons(Composite bar) {
        return this.button(bar, I18n.text(StoreMessages.DIALOG_CLOSE), this::dismissed);
    }

    @Override
    protected String titleText() {
        var title = this.title();
        if (title != null) {
            return I18n.text(title);
        }
        return I18n.text(switch (this.shownSeverity()) {
            case INFO -> StoreMessages.DIALOG_ALERT_TITLE_INFO;
            case SUCCESS -> StoreMessages.DIALOG_ALERT_TITLE_SUCCESS;
            case WARNING -> StoreMessages.DIALOG_ALERT_TITLE_WARNING;
            case ERROR -> StoreMessages.DIALOG_ALERT_TITLE_ERROR;
        });
    }

    @Override
    protected String messageText() {
        return I18n.text(this.message());
    }

    @Override
    protected Color accent() {
        return switch (this.shownSeverity()) {
            case INFO -> Theme.PRIMARY_BLUE;
            case SUCCESS -> Theme.FG_SUCCESS;
            case WARNING -> Theme.FG_WARNING;
            case ERROR -> Theme.FG_ERROR;
        };
    }
}
