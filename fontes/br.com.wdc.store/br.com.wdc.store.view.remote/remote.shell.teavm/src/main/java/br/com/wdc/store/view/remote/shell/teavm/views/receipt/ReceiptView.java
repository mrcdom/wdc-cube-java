package br.com.wdc.store.view.remote.shell.teavm.views.receipt;

import java.util.ArrayList;
import java.util.List;

import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptScope;
import br.com.wdc.store.presentation.presenter.restricted.receipt.structs.ReceiptForm;
import br.com.wdc.store.presentation.presenter.restricted.receipt.structs.ReceiptItem;
import br.com.wdc.store.view.remote.shell.teavm.StoreViewContract;
import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.receipt.ReceiptSharedView;

public class ReceiptView extends AbstractRemoteView {

    public static final String VIEW_ID = StoreViewContract.ReceiptScope.CLASS_ID;

    private final ReceiptSharedView shared;
    private final ReceiptScope adaptedScope = new ReceiptScope();

    public ReceiptView(String vsid) {
        super(vsid);

        this.shared = new ReceiptSharedView();
        this.shared.scopeSupplier = this::adaptScope;
        this.shared.onBack = () -> StoreViewContract.ReceiptScope.onOpenProducts(sink);
    }

    @Override
    protected VNode render() {
        return shared.renderTree();
    }

    private ReceiptScope adaptScope() {
        var state = new StoreViewContract.ReceiptScope.State(scope().getValues());
        adaptedScope.notifySuccess.set(Boolean.TRUE.equals(state.notifySuccess()));
        adaptedScope.receipt.set(adaptReceipt(state.receipt()));
        return adaptedScope;
    }

    private static ReceiptForm adaptReceipt(StoreViewContract.Structs.ReceiptForm wire) {
        if (wire == null) {
            return null;
        }
        var form = new ReceiptForm();
        form.date = wire.date();
        form.total = wire.total();
        var wireItems = wire.items();
        if (wireItems != null) {
            var items = new ArrayList<ReceiptItem>();
            for (var wireItem : wireItems) {
                items.add(receiptItem(wireItem));
            }
            form.items = items;
        } else {
            form.items = List.of();
        }
        return form;
    }

    private static ReceiptItem receiptItem(StoreViewContract.Structs.ReceiptItem wire) {
        var item = new ReceiptItem();
        var description = wire.description();
        item.description = description != null ? description : "";
        item.quantity = wire.quantity();
        item.value = wire.value();
        return item;
    }
}
