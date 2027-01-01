package br.com.wdc.store.presentation.presenter.restricted.receipt;

import java.util.Objects;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.store.api.purchase.PurchaseStructs;
import br.com.wdc.store.api.purchase.ReceiptQuery;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.presentation.exception.PurchaseNotFoundException;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeKeys;
import br.com.wdc.store.presentation.presenter.restricted.receipt.structs.ReceiptForm;

public class ReceiptPresenter extends AbstractCubePresenter<StoreApplication, ReceiptScope> {

    // :: Private Class Fields

    // :: Public Instance Fields


    // :: Internal Instance Fields


    // :: Constructor

    public ReceiptPresenter(StoreApplication app) {
        super(app, new ReceiptScope());
        this.scope.onOpenProducts.bind(this::onOpenProducts);
        this.scope.onDownload.bind(this::onDownload);
    }

    // :: Events

    /** The receipt on screen as a text file, in the user's language. */
    private void onDownload() {
        var receipt = this.scope.receipt.get();
        if (receipt != null) {
            this.scope.download.set(ReceiptFile.of(receipt, this.app.clientLocale()
                    .language()));
        }
    }

    private void onOpenProducts() {
        new HomeKeys(this.app).flip();
    }

    // :: Cube API

    @Override
    public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
        var keys = new ReceiptKeys(this.app, intent);
        var shownId = this.shownPurchaseId();
        var pPurchaseId = keys.purchaseId() != null ? keys.purchaseId() : shownId;
        if (pPurchaseId == null) {
            // No usable id in the address: nothing to show; go to the home, with the intent in transit
            new HomeKeys(this.app, intent).flip();
            return false;
        }
        this.scope.notifySuccess.set(keys.purchaseMade());

        if (!Objects.equals(pPurchaseId, shownId)) {
            this.scope.receipt.set(this.loadReceipt(pPurchaseId));
        }

        if (initialization) {

            if (this.scope.receipt.get() == null) {
                throw new AssertionError("Missing receipt");
            }
        }

        // Read on every call: a reused presenter goes where its parent puts it now, not where it was first put
        keys.showInParent(this.scope);

        return true;
    }

    @Override
    public void publishParameters(CubeIntent intent) {
        new ReceiptKeys(this.app, intent)
                .withPurchaseId(this.shownPurchaseId());
    }

    /** The purchase whose receipt is shown: kept in the scope, so a failed navigation gives it back with the receipt. */
    private Long shownPurchaseId() {
        var receipt = this.scope.receipt.get();
        return receipt != null ? receipt.purchaseId : null;
    }

    /** The client told another time zone: the receipt's day is made in it, so the receipt shown is read again. */
    public void timeZoneChanged() {
        var purchaseId = this.shownPurchaseId();
        if (purchaseId != null) {
            this.scope.receipt.set(this.loadReceipt(purchaseId));
        }
    }

    // :: Data Loaders

    private ReceiptForm loadReceipt(Long purchaseId) {
        try {
            return ReceiptForm.of(this.app.actions()
                    .run(new ReceiptQuery()
                            .withPurchaseId(purchaseId))
                    .receipt(), this.app.clock()
                            .getZone());
        } catch (ApiException caught) {
            if (caught.is(PurchaseStructs.Error.NOT_FOUND)) {
                throw new PurchaseNotFoundException();
            }
            throw caught;
        }
    }

}
