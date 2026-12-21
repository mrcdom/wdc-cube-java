package br.com.wdc.store.view.remote.shell.teavm.views.dialog;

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

import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.teavm.commons.I18n;
import br.com.wdc.store.view.teavm.commons.VNode;

/**
 * What a confirmation and an alert share: a backdrop over the whole page and a card on it, with an accent icon, the
 * title, the message and the buttons. A click on the backdrop or Escape closes it the other way ({@link #dismiss()}),
 * and the answer goes once: a second click while the server takes the dialog away sends nothing.
 */
abstract class AbstractDialogView extends AbstractRemoteView {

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

    /** The user answered: nothing more goes until the server shows a dialog again. */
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

    protected AbstractDialogView(String vsid) {
        super(vsid);
        getElement().setAttribute("class", Sel.BACKDROP);
        getElement().setAttribute("tabindex", "-1");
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

    /** Runs {@code action} once per dialog shown. */
    protected final void answer(Runnable action) {
        if (!answered) {
            answered = true;
            action.run();
        }
    }

    private void dismiss() {
        answer(this::dismissed);
    }

    @Override
    protected VNode render() {
        var buttons = new ArrayList<VNode>();
        var choices = choices();
        for (int i = 0; i < choices.size(); i++) {
            var choice = choices.get(i);
            var button = spButton(choice.variant())
                    .children(span().text(I18n.text(choice.label())))
                    .on("click", useCallback("choice:" + choice.key(), evt -> answer(choice.action())));
            if (i == choices.size() - 1) {
                button = button.ref(this::focusOnce);
            }
            buttons.add(button);
        }

        // @formatter:off
        return div(Sel.BACKDROP)
            .attr("role", "presentation")
            .on("click", backdropListener)
            .on("keydown", keyListener)
            .children(
              div(clsx(Sel.CARD, accent()))
                .attr("role", "dialog")
                .attr("aria-modal", "true")
                .on("click", cardListener)
                .children(
                  div(Sel.HEADER).children(
                    span(clsx(Sel.ICON, icon())),
                    el("h2").cls(Sel.TITLE).text(I18n.text(title()))),
                  p(Sel.MESSAGE).text(I18n.text(message())),
                  div(Sel.BUTTONS).children(buttons)));
        // @formatter:on
    }

    private void focusOnce(HTMLElement button) {
        if (!focused) {
            focused = true;
            button.focus();
        }
    }
}
