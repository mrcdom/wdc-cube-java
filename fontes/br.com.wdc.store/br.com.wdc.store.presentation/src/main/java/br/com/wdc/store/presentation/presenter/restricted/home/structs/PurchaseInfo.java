package br.com.wdc.store.presentation.presenter.restricted.home.structs;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import br.com.wdc.store.api.purchase.PurchasesPageQuery.PurchaseSummary;

@SuppressWarnings("java:S1948")
public class PurchaseInfo implements Serializable {

    private static final long serialVersionUID = 5212741192677222435L;

    public long id;
    public long date;
    public double total;
    public List<String> items;

    public static PurchaseInfo of(PurchaseSummary src) {
        if (src == null) {
            return null;
        }

        var tgt = new PurchaseInfo();
        tgt.id = Optional.ofNullable(src.id()).orElse(-1L);
        tgt.date = Optional.ofNullable(src.date()).orElse(0L);
        tgt.total = Optional.ofNullable(src.total()).orElse(0.0);
        tgt.items = new ArrayList<>(Optional.ofNullable(src.items()).orElse(List.of()));
        return tgt;
    }

}
