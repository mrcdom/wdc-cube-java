package br.com.wdc.store.presentation.presenter.restricted.receipt.structs;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import br.com.wdc.store.api.purchase.ReceiptQuery.Receipt;

@SuppressWarnings("java:S1948")
public class ReceiptForm implements Serializable {

    private static final long serialVersionUID = -3783933804174247490L;

    /** The purchase this receipt is of. */
    public Long purchaseId;
    public Long date;
    public List<ReceiptItem> items;
    public Double total;

    public static ReceiptForm of(Receipt src) {
        if (src == null) {
            return null;
        }

        var tgt = new ReceiptForm();
        tgt.purchaseId = src.purchaseId();
        tgt.date = src.date();
        tgt.items = new ArrayList<>();
        for (var line : Optional.ofNullable(src.items()).orElse(List.of())) {
            tgt.items.add(ReceiptItem.of(line));
        }
        tgt.total = src.total();
        return tgt;
    }

}
