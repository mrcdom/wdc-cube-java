package br.com.wdc.store.view.teavm.views.dialog;

import static br.com.wdc.store.view.teavm.commons.Swc.spButton;
import static br.com.wdc.store.view.teavm.commons.VNode.clsx;
import static br.com.wdc.store.view.teavm.commons.VNode.div;
import static br.com.wdc.store.view.teavm.commons.VNode.el;
import static br.com.wdc.store.view.teavm.commons.VNode.p;
import static br.com.wdc.store.view.teavm.commons.VNode.span;

import java.util.ArrayList;
import java.util.List;

import org.teavm.jso.dom.events.Event;
import org.teavm.jso.dom.events.EventListener;
import org.teavm.jso.dom.events.KeyboardEvent;
import org.teavm.jso.dom.html.HTMLElement;

import br.com.wdc.framework.cube.Scope;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.view.teavm.app.StoreTeaVMApplication;
import br.com.wdc.store.view.teavm.commons.I18n;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.views.AbstractVDomView;

/**
 * What a confirmation and an alert share: a backdrop over the whole page and a card on it, with an accent icon, the
 * title, the message and the buttons; the root view puts it over the content while its scope is the root's
 * {@code dialog}. A click on the backdrop or Escape closes it the other way ({@link #dismissed()}). The answer goes
 * once, as an action of the view: a second click before the dialog leaves sends nothing.
 */
abstract class AbstractDialogView<S extends Scope> extends AbstractVDomView<S> {

    @SuppressWarnings("java:S1214")
    interface Sel {
        String BACKDROP = "app-dialog-backdrop";
        String CARD = "app-dialog-card";
        String HEADER = "app-dialog-header";
        String ICON = "app-dialog-icon";
        String TITLE = "app-dialog-title";
        String MESSAGE = "app-dialog-message";
        String BUTTONS = "app-dialog-buttons";

        String ACCENT_INFO = "app-dialog-info";
        String ACCENT_SUCCESS = "app-dialog-success";
        String ACCENT_WARNING = "app-dialog-warning";
        String ACCENT_ERROR = "app-dialog-error";

        String ICON_QUESTION = "bi bi-question-circle-fill";
        String ICON_INFO = "bi bi-info-circle-fill";
        String ICON_SUCCESS = "bi bi-check-circle-fill";
        String ICON_WARNING = "bi bi-exclamation-triangle-fill";
        String ICON_ERROR = "bi bi-x-circle-fill";
    }

    /** One button of the dialog. */
    record Choice(String key, Message label, String variant, Runnable action) {
    }

    /** The user answered: nothing more goes from this dialog. */
    private boolean answered;

    /** The default button got the focus once, when the dialog showed. */
    private boolean focused;

    private final EventListener<Event> backdropListener = evt -> dismiss();

    private final EventListener<Event> cardListener = Event::stopPropagation;

    private final EventListener<KeyboardEvent> keyListener = evt -> {
        if ("Escape".equals(evt.getKey())) {
            evt.preventDefault();
            dismiss();
        }
    };

    protected AbstractDialogView(String instanceId, StoreTeaVMApplication app, S scope) {
        super(instanceId, app, scope);
        this.element.setAttribute("class", Sel.BACKDROP);
        this.element.setAttribute("tabindex", "-1");
    }

    /** The accent class, by what the dialog says. */
    protected abstract String accent();

    /** The icon class, by what the dialog says. */
    protected abstract String icon();

    /** The title shown. */
    protected abstract Message title();

    /** The message shown. */
    protected abstract Message message();

    /** The buttons, from left to right; the last one is the default and gets the focus. */
    protected abstract List<Choice> choices();

    /** Closed any other way: a click on the backdrop or Escape. */
    protected abstract void dismissed();

    /** Runs {@code action} once, as an action of the view. */
    private void answer(String context, Runnable action) {
        if (!this.answered) {
            this.answered = true;
            this.safeAction(context, action);
        }
    }

    private void dismiss() {
        this.answer("Dismiss dialog", this::dismissed);
    }

    @Override
    protected VNode render() {
        var buttons = new ArrayList<VNode>();
        var choices = this.choices();
        for (int i = 0; i < choices.size(); i++) {
            var choice = choices.get(i);
            var button = spButton(choice.variant())
                    .children(span().text(I18n.text(choice.label())))
                    .on("click", useCallback("choice:" + choice.key(),
                            evt -> this.answer("Dialog " + choice.key(), choice.action())));
            if (i == choices.size() - 1) {
                button = button.ref(this::focusOnce);
            }
            buttons.add(button);
        }

        // @formatter:off
        return div(Sel.BACKDROP)
            .attr("role", "presentation")
            .on("click", this.backdropListener)
            .on("keydown", this.keyListener)
            .children(
              div(clsx(Sel.CARD, this.accent()))
                .attr("role", "dialog")
                .attr("aria-modal", "true")
                .on("click", this.cardListener)
                .children(
                  div(Sel.HEADER).children(
                    span(clsx(Sel.ICON, this.icon())),
                    el("h2").cls(Sel.TITLE).text(I18n.text(this.title()))),
                  p(Sel.MESSAGE).text(I18n.text(this.message())),
                  div(Sel.BUTTONS).children(buttons)));
        // @formatter:on
    }

    private void focusOnce(HTMLElement button) {
        if (!this.focused) {
            this.focused = true;
            button.focus();
        }
    }
}
