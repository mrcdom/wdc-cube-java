package br.com.wdc.store.presentation.presenter.restricted.receipt.structs;

import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import br.com.wdc.store.api.purchase.ReceiptQuery.Receipt;

@SuppressWarnings("java:S1948")
public class ReceiptForm implements Serializable {

    private static final long serialVersionUID = -3783933804174247490L;

    /** The purchase this receipt is of. */
    public Long purchaseId;
    /** The day it was bought, in the client's time zone; {@code null} when the server told none. */
    public LocalDate date;
    public List<ReceiptItem> items;
    public Double total;

    /** The receipt as the screen shows it, its day in {@code zone}, the client's. */
    public static ReceiptForm of(Receipt src, ZoneId zone) {
        if (src == null) {
            return null;
        }

        var tgt = new ReceiptForm();
        tgt.purchaseId = src.purchaseId();
        tgt.date = src.purchasedAt() != null
                ? Instant.ofEpochMilli(src.purchasedAt())
                        .atZone(zone)
                        .toLocalDate()
                : null;
        tgt.items = new ArrayList<>();
        for (var line : Optional.ofNullable(src.lines()).orElse(List.of())) {
            tgt.items.add(ReceiptItem.of(line));
        }
        tgt.total = src.total();
        return tgt;
    }

    /** Equal by value: a list of equal items set again into a prop is no change, and does not go to the client again. */
    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ReceiptForm other)) {
            return false;
        }
        return Objects.equals(purchaseId, other.purchaseId)
                && Objects.equals(date, other.date)
                && Objects.equals(items, other.items)
                && Objects.equals(total, other.total);
    }

    @Override
    public int hashCode() {
        return Objects.hash(purchaseId, date, items, total);
    }

}
