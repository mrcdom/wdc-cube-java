package br.com.wdc.store.view.remote.shell.cn1.views.dialog;

import br.com.wdc.store.view.remote.shell.cn1.Sel;

/** Dialog selectors (UIIDs) — mirrors {@code views/dialog/_dialog.scss}. Inherits the global ones. */
public final class DialogSel extends Sel {

    public static final DialogSel INSTANCE = new DialogSel();

    private DialogSel() {
        // singleton
    }

    public final String DIALOG_SCRIM = "DlgScrim";
    public final String DIALOG_CARD = "DlgCard";
    public final String DIALOG_ICON = "DlgIcon";
    public final String DIALOG_TITLE = "DlgTitle";
    public final String DIALOG_MESSAGE = "DlgMessage";
    public final String DIALOG_ACTIONS = "DlgActions";
}
