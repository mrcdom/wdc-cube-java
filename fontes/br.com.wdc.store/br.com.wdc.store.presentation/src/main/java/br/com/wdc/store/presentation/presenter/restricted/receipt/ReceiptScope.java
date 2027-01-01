package br.com.wdc.store.presentation.presenter.restricted.receipt;

import br.com.wdc.framework.cube.DownloadProp;
import br.com.wdc.framework.cube.Event;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.store.presentation.presenter.restricted.receipt.structs.ReceiptForm;

/** What the receipt draws ({@link ReceiptPresenter}): the purchase and whether it was just made. */
public class ReceiptScope extends Scope {

    public static final String CLASS_ID = "e8d0bd8ae3bc";

    public final Prop<Boolean> notifySuccess = prop("notifySuccess", false);
    public final Prop<ReceiptForm> receipt = prop("receipt");

    /** The receipt as a file, once the user asks for it: the view saves it, and it empties once fetched. */
    public final DownloadProp download = downloadProp("download");

    public final Event onOpenProducts = event(1);
    public final Event onDownload = event(2);

}
