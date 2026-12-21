package br.com.wdc.store.view.teavm.commons.views.dialog;

import static br.com.wdc.store.view.teavm.commons.Swc.spButton;
import static br.com.wdc.store.view.teavm.commons.VNode.clsx;
import static br.com.wdc.store.view.teavm.commons.VNode.div;
import static br.com.wdc.store.view.teavm.commons.VNode.el;
import static br.com.wdc.store.view.teavm.commons.VNode.p;
import static br.com.wdc.store.view.teavm.commons.VNode.span;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

import org.teavm.jso.dom.events.Event;
import org.teavm.jso.dom.events.EventListener;
import org.teavm.jso.dom.events.KeyboardEvent;
import org.teavm.jso.dom.html.HTMLElement;

import br.com.wdc.framework.cube.AlertSeverity;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.view.teavm.commons.I18n;
import br.com.wdc.store.view.teavm.commons.SharedVDomView;
import br.com.wdc.store.view.teavm.commons.VNode;

/**
 * Shared dialog view, for a confirmation and an alert: a backdrop over the whole page and a card on it, with an accent
 * icon, the title, the message and the buttons; the root view puts it over the content while its scope is the root's
 * {@code dialog}. A click on the backdrop or Escape closes it the other way ({@link Content#dismiss()}). The answer goes
 * once, through {@link #runAnswer}: a second click before the dialog leaves sends nothing.
 */
public class DialogSharedView extends SharedVDomView {

    @SuppressWarnings("java:S1214")
    private interface Sel {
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
    public record Choice(String key, Message label, String variant, Runnable action) {
    }

    /**
     * What the dialog shows: its accent and icon classes, the title, the message, the buttons from left to right (the
     * last one is the default and gets the focus), and what closing it any other way does.
     */
    public record Content(String accent, String icon, Message title, Message message, List<Choice> choices,
            Runnable dismiss) {

        /** A question answered yes or no; closed any other way, the answer is no. */
        public static Content confirm(Message title, Message message, Runnable onNo, Runnable onYes) {
            return new Content(
                    Sel.ACCENT_INFO,
                    Sel.ICON_QUESTION,
                    title != null ? title : Messages.dialogConfirmTitle(),
                    message,
                    List.of(
                            new Choice("no", Messages.dialogNo(), "secondary", onNo),
                            new Choice("yes", Messages.dialogYes(), "accent", onYes)),
                    onNo);
        }

        /**
         * A notice the user closes, its accent, icon and default title by its severity ({@code null} is
         * {@link AlertSeverity#INFO}); closed any other way, it is closed.
         */
        public static Content alert(AlertSeverity severity, Message title, Message message, Runnable onClose) {
            var shown = severity != null ? severity : AlertSeverity.INFO;
            return new Content(
                    switch (shown) {
                        case INFO -> Sel.ACCENT_INFO;
                        case SUCCESS -> Sel.ACCENT_SUCCESS;
                        case WARNING -> Sel.ACCENT_WARNING;
                        case ERROR -> Sel.ACCENT_ERROR;
                    },
                    switch (shown) {
                        case INFO -> Sel.ICON_INFO;
                        case SUCCESS -> Sel.ICON_SUCCESS;
                        case WARNING -> Sel.ICON_WARNING;
                        case ERROR -> Sel.ICON_ERROR;
                    },
                    title != null ? title : switch (shown) {
                        case INFO -> Messages.dialogAlertTitleInfo();
                        case SUCCESS -> Messages.dialogAlertTitleSuccess();
                        case WARNING -> Messages.dialogAlertTitleWarning();
                        case ERROR -> Messages.dialogAlertTitleError();
                    },
                    message,
                    List.of(new Choice("close", Messages.dialogClose(), "accent", onClose)),
                    onClose);
        }
    }

    // -- External bindings --

    public Supplier<Content> contentSupplier;

    /** Runs an answer, given what it is ({@code "Dialog yes"}, {@code "Dismiss dialog"}) and the action. */
    public BiConsumer<String, Runnable> runAnswer = (context, action) -> action.run();

    // -- Local state --

    /** The user answered: nothing more goes from this dialog. */
    private boolean answered;

    /** The default button got the focus once, when the dialog showed. */
    private boolean focused;

    // -- Stable event listeners --

    private final EventListener<Event> backdropListener = evt -> dismiss();

    private final EventListener<Event> cardListener = Event::stopPropagation;

    private final EventListener<KeyboardEvent> keyListener = evt -> {
        if ("Escape".equals(evt.getKey())) {
            evt.preventDefault();
            dismiss();
        }
    };

    /** Prepares the element of the view that draws the dialog: the backdrop, focusable, empty until it first draws. */
    public static void prepareHost(HTMLElement element) {
        element.setAttribute("class", Sel.BACKDROP);
        element.setAttribute("tabindex", "-1");
    }

    /** Runs {@code action} once per dialog shown. */
    private void answer(String context, Runnable action) {
        if (!this.answered) {
            this.answered = true;
            this.runAnswer.accept(context, action);
        }
    }

    private void dismiss() {
        this.answer("Dismiss dialog", this.contentSupplier.get().dismiss());
    }

    // -- Render --

    @Override
    public VNode render() {
        var content = this.contentSupplier.get();
        var buttons = new ArrayList<VNode>();
        var choices = content.choices();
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
              div(clsx(Sel.CARD, content.accent()))
                .attr("role", "dialog")
                .attr("aria-modal", "true")
                .on("click", this.cardListener)
                .children(
                  div(Sel.HEADER).children(
                    span(clsx(Sel.ICON, content.icon())),
                    el("h2").cls(Sel.TITLE).text(I18n.text(content.title()))),
                  p(Sel.MESSAGE).text(I18n.text(content.message())),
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
