package br.com.wdc.store.presentation.presenter.restricted.home.structs;

import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import br.com.wdc.store.api.purchase.PurchasesPageQuery.PurchaseSummary;

@SuppressWarnings("java:S1948")
public class PurchaseInfo implements Serializable {

    private static final long serialVersionUID = 5212741192677222435L;

    public long id;
    /** The day it was bought, in the client's time zone; {@code null} when the server told none. */
    public LocalDate date;
    public double total;
    public List<String> items;

    /** The purchase as the Home shows it, its day in {@code zone}, the client's. */
    public static PurchaseInfo of(PurchaseSummary src, ZoneId zone) {
        if (src == null) {
            return null;
        }

        var tgt = new PurchaseInfo();
        tgt.id = Optional.ofNullable(src.id()).orElse(-1L);
        tgt.date = src.purchasedAt() != null
                ? Instant.ofEpochMilli(src.purchasedAt())
                        .atZone(zone)
                        .toLocalDate()
                : null;
        tgt.total = Optional.ofNullable(src.total()).orElse(0.0);
        tgt.items = new ArrayList<>(Optional.ofNullable(src.productNames()).orElse(List.of()));
        return tgt;
    }

    /** Equal by value: a list of equal items set again into a prop is no change, and does not go to the client again. */
    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof PurchaseInfo other)) {
            return false;
        }
        return id == other.id
                && Objects.equals(date, other.date)
                && Double.compare(total, other.total) == 0
                && Objects.equals(items, other.items);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, date, total, items);
    }

}
