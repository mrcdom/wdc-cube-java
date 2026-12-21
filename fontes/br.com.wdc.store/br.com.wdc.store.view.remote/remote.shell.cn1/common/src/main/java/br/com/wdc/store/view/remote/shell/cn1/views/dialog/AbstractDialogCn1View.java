package br.com.wdc.store.view.remote.shell.cn1.views.dialog;

import java.util.function.Consumer;

import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.ui.plaf.Border;

import br.com.wdc.store.view.remote.shell.cn1.StoreCn1RemoteApp;
import br.com.wdc.store.view.remote.shell.cn1.bridge.AbstractCn1View;
import br.com.wdc.store.view.remote.shell.cn1.bridge.BridgeSession;
import br.com.wdc.store.view.remote.shell.cn1.theme.Colors;
import br.com.wdc.store.view.remote.shell.cn1.util.Cn1Dom;
import br.com.wdc.store.view.remote.shell.cn1.util.Guard;
import br.com.wdc.store.view.remote.shell.cn1.util.Px;

/**
 * Base of the application's dialogs (confirmation, alert): a translucent scrim over the whole screen and, centered on
 * it, a card with the accent icon, the title, the message and the buttons. The root view draws it over the content
 * ({@code dialogViewId}). A tap on the scrim is the dialog closed another way: {@link #onDismiss()}.
 */
public abstract class AbstractDialogCn1View extends AbstractCn1View {

    protected static final DialogSel sel = DialogSel.INSTANCE;

    /** The widest the card gets (mm); on a narrow screen it keeps {@link #CARD_MARGIN_MM} from each side. */
    private static final float CARD_MAX_MM = 90f;
    private static final float CARD_MARGIN_MM = 5f;

    /** Opacity (0-255) of the scrim over the content. */
    private static final int SCRIM_ALPHA = 128;

    private Container card;
    private Label icon;
    private Consumer<String> title;
    private Consumer<String> message;
    private Container actions;

    /** The icon and colour last applied: re-baked only when they change. */
    private char shownIcon;
    private int shownAccent = -1;
    private int shownInset = -1;

    protected AbstractDialogCn1View(String vsid, BridgeSession session, StoreCn1RemoteApp app) {
        super(vsid, session, app);
    }

    @Override
    protected final Container build() {
        return Cn1Dom.render(new LayeredLayout(), (dom, r) -> {
            dom.button(b -> {
                b.setUIID(sel.DIALOG_SCRIM);
                b.getAllStyles().setBgColor(Colors.SCRIM);
                b.getAllStyles().setBgTransparency(SCRIM_ALPHA);
                b.getAllStyles().setBorder(Border.createEmpty());
                b.addActionListener(e -> onDismiss());
            });
            card = dom.boxY(c -> {
                c.setUIID(sel.DIALOG_CARD);
                dom.container(new FlowLayout(Component.CENTER, Component.CENTER), null, wrap -> {
                    icon = dom.label(l -> l.setUIID(sel.DIALOG_ICON));
                });
                title = Guard.text(dom.label(l -> l.setUIID(sel.DIALOG_TITLE)));
                SpanLabel text = dom.spanLabel(l -> l.setTextUIID(sel.DIALOG_MESSAGE));
                text.setUIID(sel.DIALOG_MESSAGE);
                message = Guard.text(text);
                actions = dom.container(new FlowLayout(Component.CENTER, Component.CENTER), null,
                        a -> a.setUIID(sel.DIALOG_ACTIONS));
            });
            addButtons(actions);
        });
    }

    /** Adds the dialog's buttons to {@code actions}, built once. */
    protected abstract void addButtons(Container actions);

    /** The dialog closed another way than by its buttons (a tap on the scrim, the device's Back key). */
    protected abstract void onDismiss();

    /** Closes the dialog as a tap on the scrim does: the confirm answers no, the alert closes. */
    public void dismiss() {
        onDismiss();
    }

    /** A button of the dialog, primary (filled) or not. */
    protected static Button button(String text, boolean primary, Runnable onClick) {
        Button b = new Button(text);
        b.setUIID(primary ? sel.PRIMARY_BUTTON : sel.BACK_BUTTON);
        b.addActionListener(e -> onClick.run());
        return b;
    }

    /** Shows what the dialog says, with the icon in the accent colour. */
    protected final void show(char iconCode, int accent, String titleText, String messageText) {
        if (iconCode != shownIcon || accent != shownAccent) {
            shownIcon = iconCode;
            shownAccent = accent;
            icon.getAllStyles().setFgColor(accent);
            FontImage.setMaterialIcon(icon, iconCode, 6f);
        }
        title.accept(titleText);
        message.accept(messageText);
        centerCard();
    }

    /** Centers the card, no wider than {@link #CARD_MAX_MM} (recomputed on each update: a resize redraws). */
    private void centerCard() {
        int width = Display.getInstance().getDisplayWidth();
        int inset = Math.max(Px.mm(CARD_MARGIN_MM), (width - Px.mm(CARD_MAX_MM)) / 2);
        if (inset == shownInset) {
            return;
        }
        shownInset = inset;
        Container root = card.getParent();
        ((LayeredLayout) root.getLayout()).setInsets(card, "auto " + inset + "px auto " + inset + "px");
        root.revalidateLater();
    }
}
