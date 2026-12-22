package br.com.wdc.store.presentation.presenter.restricted.receipt.structs;

import java.io.Serializable;
import java.util.Objects;
import java.util.Optional;

import br.com.wdc.store.api.purchase.ReceiptQuery.ReceiptLine;

public class ReceiptItem implements Serializable {

    private static final long serialVersionUID = -646852243709419945L;

    public long id;
    public String description;
    public double value;
    public int quantity;

    public static ReceiptItem of(ReceiptLine src) {
        if (src == null) {
            return null;
        }

        var tgt = new ReceiptItem();
        tgt.id = Optional.ofNullable(src.id()).orElse(0L);
        tgt.value = Optional.ofNullable(src.value()).orElse(0.0);
        tgt.quantity = Optional.ofNullable(src.quantity()).orElse(0);
        tgt.description = src.description();
        return tgt;
    }

    /** Equal by value: a list of equal items set again into a prop is no change, and does not go to the client again. */
    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ReceiptItem other)) {
            return false;
        }
        return id == other.id
                && Objects.equals(description, other.description)
                && Double.compare(value, other.value) == 0
                && quantity == other.quantity;
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, description, value, quantity);
    }

}
