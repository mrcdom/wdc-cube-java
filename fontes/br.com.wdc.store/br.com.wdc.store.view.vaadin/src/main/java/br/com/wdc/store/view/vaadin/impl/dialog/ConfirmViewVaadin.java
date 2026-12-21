package br.com.wdc.store.view.vaadin.impl.dialog;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Paragraph;

import br.com.wdc.framework.cube.ConfirmScope;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.view.vaadin.StoreVaadinApplication;

/** The view of a confirmation: its title, its question, and the buttons yes and no. Dismissed, the answer is no. */
public class ConfirmViewVaadin extends AbstractDialogViewVaadin<ConfirmScope<Message>> {

    private Paragraph messageElm;

    public ConfirmViewVaadin(StoreVaadinApplication app, ConfirmScope<Message> scope) {
        super("confirm", app, scope);
    }

    @Override
    public void recreate() {
        super.recreate();
        this.messageElm = null;
    }

    @Override
    public void doUpdate() {
        var dialog = this.dialog();
        if (this.notRendered) {
            this.messageElm = new Paragraph();
            this.messageElm.getStyle()
                    .set("margin", "0")
                    .set("color", "var(--lumo-body-text-color)");
            dialog.add(this.messageElm);

            var no = new Button(text(StoreMessages.DIALOG_NO), e -> safeAction("Answer no", this.scope.onNo::run));
            no.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
            var yes = new Button(text(StoreMessages.DIALOG_YES), e -> safeAction("Answer yes", this.scope.onYes::run));
            yes.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
            dialog.getFooter().add(no, yes);
            this.notRendered = false;
        }

        var title = this.scope.title.get();
        dialog.setHeaderTitle(title != null ? text(title) : text(StoreMessages.DIALOG_CONFIRM_TITLE));
        this.messageElm.setText(text(this.scope.message.get()));
    }

    @Override
    protected void dismissed() {
        this.scope.onNo.run();
    }
}
