package br.com.wdc.store.view.remote.shell.teavm.views.receipt;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import br.com.wdc.framework.cube.remote.bridge.teavm.ScopeCoordinator;
import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptScope;
import br.com.wdc.store.presentation.presenter.restricted.receipt.structs.ReceiptForm;
import br.com.wdc.store.presentation.presenter.restricted.receipt.structs.ReceiptItem;
import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.remote.shell.teavm.contract.presenter.restricted.receipt.ReceiptScopeContract;
import br.com.wdc.store.view.remote.shell.teavm.contract.presenter.restricted.receipt.structs.ReceiptFormContract;
import br.com.wdc.store.view.remote.shell.teavm.contract.presenter.restricted.receipt.structs.ReceiptItemContract;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.receipt.ReceiptSharedView;

public class ReceiptView extends AbstractRemoteView {

    public static final String VIEW_ID = ReceiptScopeContract.ReceiptEmitter.CLASS_ID;

    private final ReceiptScopeContract.ReceiptEmitter send = new ReceiptScopeContract.ReceiptEmitter(sink);

    private final ReceiptSharedView shared;
    private final ReceiptScope adaptedScope = new ReceiptScope();

    public ReceiptView(String vsid) {
        super(vsid);

        this.shared = new ReceiptSharedView();
        this.shared.scopeSupplier = this::adaptScope;
        this.shared.onBack = send::onOpenProducts;
        this.shared.onDownload = send::onDownload;
    }

    @Override
    protected VNode render() {
        return shared.renderTree();
    }

    private ReceiptScope adaptScope() {
        var state = new ReceiptScopeContract.ReceiptState(scope().getValues());
        adaptedScope.notifySuccess.set(Boolean.TRUE.equals(state.notifySuccess()));
        adaptedScope.receipt.set(adaptReceipt(state.receipt()));
        var download = state.download();
        if (download != null) {
            ScopeCoordinator.INSTANCE.saveDownload(download.json()); // once per file
        }
        return adaptedScope;
    }

    private static ReceiptForm adaptReceipt(ReceiptFormContract wire) {
        if (wire == null) {
            return null;
        }
        var form = new ReceiptForm();
        form.date = wire.date() != null ? LocalDate.parse(wire.date()) : null;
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

    private static ReceiptItem receiptItem(ReceiptItemContract wire) {
        var item = new ReceiptItem();
        var description = wire.description();
        item.description = description != null ? description : "";
        item.quantity = wire.quantity();
        item.value = wire.value();
        return item;
    }
}
