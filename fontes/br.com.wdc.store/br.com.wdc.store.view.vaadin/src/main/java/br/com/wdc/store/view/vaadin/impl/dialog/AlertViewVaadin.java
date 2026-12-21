package br.com.wdc.store.view.vaadin.impl.dialog;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;

import br.com.wdc.framework.cube.AlertScope;
import br.com.wdc.framework.cube.AlertSeverity;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.view.vaadin.StoreVaadinApplication;

/**
 * The view of an alert: an icon in the severity's colour, its title (by the severity when the scope has none), what it
 * says, and the button that closes it. Dismissed, it is closed.
 */
public class AlertViewVaadin extends AbstractDialogViewVaadin<AlertScope<Message>> {

    private HorizontalLayout bodyElm;
    private Icon iconElm;
    private Paragraph messageElm;
    private AlertSeverity shownSeverity;

    public AlertViewVaadin(StoreVaadinApplication app, AlertScope<Message> scope) {
        super("alert", app, scope);
    }

    @Override
    public void recreate() {
        super.recreate();
        this.bodyElm = null;
        this.iconElm = null;
        this.messageElm = null;
        this.shownSeverity = null;
    }

    @Override
    public void doUpdate() {
        var dialog = this.dialog();
        if (this.notRendered) {
            this.bodyElm = new HorizontalLayout();
            this.bodyElm.setAlignItems(FlexComponent.Alignment.START);
            this.bodyElm.setPadding(false);
            this.messageElm = new Paragraph();
            this.messageElm.getStyle()
                    .set("margin", "0")
                    .set("color", "var(--lumo-body-text-color)");
            dialog.add(this.bodyElm);

            var close = new Button(text(StoreMessages.DIALOG_CLOSE),
                    e -> safeAction("Close alert", this.scope.onClose::run));
            close.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
            dialog.getFooter().add(close);
            this.notRendered = false;
        }

        var severity = this.scope.severity.get() != null ? this.scope.severity.get() : AlertSeverity.INFO;
        if (severity != this.shownSeverity) {
            this.iconElm = iconOf(severity).create();
            this.iconElm.setSize("28px");
            this.iconElm.setColor(colorOf(severity));
            this.iconElm.getStyle().set("flex-shrink", "0");
            this.bodyElm.removeAll();
            this.bodyElm.add(this.iconElm, this.messageElm);
            this.shownSeverity = severity;
        }

        var title = this.scope.title.get();
        dialog.setHeaderTitle(title != null ? text(title) : text(titleOf(severity)));
        this.messageElm.setText(text(this.scope.message.get()));
    }

    @Override
    protected void dismissed() {
        this.scope.onClose.run();
    }

    private static VaadinIcon iconOf(AlertSeverity severity) {
        return switch (severity) {
            case INFO -> VaadinIcon.INFO_CIRCLE;
            case SUCCESS -> VaadinIcon.CHECK_CIRCLE;
            case WARNING -> VaadinIcon.WARNING;
            case ERROR -> VaadinIcon.CLOSE_CIRCLE;
        };
    }

    /** The accent of the severity, from the design tokens. */
    private static String colorOf(AlertSeverity severity) {
        return switch (severity) {
            case INFO -> "var(--store-color-primary)";
            case SUCCESS -> "var(--store-color-success)";
            case WARNING -> "var(--store-color-warning)";
            case ERROR -> "var(--store-color-error)";
        };
    }

    private static String titleOf(AlertSeverity severity) {
        return switch (severity) {
            case INFO -> StoreMessages.DIALOG_ALERT_TITLE_INFO;
            case SUCCESS -> StoreMessages.DIALOG_ALERT_TITLE_SUCCESS;
            case WARNING -> StoreMessages.DIALOG_ALERT_TITLE_WARNING;
            case ERROR -> StoreMessages.DIALOG_ALERT_TITLE_ERROR;
        };
    }
}
