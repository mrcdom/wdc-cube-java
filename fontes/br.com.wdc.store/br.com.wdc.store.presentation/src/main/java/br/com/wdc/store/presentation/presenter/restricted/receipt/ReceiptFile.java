package br.com.wdc.store.presentation.presenter.restricted.receipt;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Map;

import br.com.wdc.framework.cube.Download;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.presentation.presenter.restricted.receipt.structs.ReceiptForm;

/** A receipt as a text file, in the user's language: a line per item, and the total; prices in US dollars. */
final class ReceiptFile {

    private ReceiptFile() {
    }

    static Download of(ReceiptForm receipt, String language) {
        var id = String.valueOf(receipt.purchaseId);
        var out = new StringBuilder();
        out.append(StoreMessages.format(language, "receipt.fileTitle", Map.of("id", id)))
                .append('\n');
        if (receipt.date != null) {
            out.append(StoreMessages.text(language, "receipt.date"))
                    .append(' ')
                    .append(StoreMessages.dateText(language, Instant.ofEpochMilli(receipt.date)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                            .toString()))
                    .append('\n');
        }
        out.append('\n')
                .append(String.format(Locale.ROOT, "%-40s %6s %14s%n", StoreMessages.text(language, "receipt.item"),
                        StoreMessages.text(language, "receipt.quantity"), StoreMessages.text(language, "receipt.price")));
        if (receipt.items != null) {
            for (var item : receipt.items) {
                out.append(String.format(Locale.ROOT, "%-40s %6d %14s%n", item.description, item.quantity,
                        usd(item.value)));
            }
        }
        out.append('\n')
                .append(StoreMessages.text(language, "receipt.total"))
                .append(' ')
                .append(usd(receipt.total != null ? receipt.total : 0.0))
                .append('\n');
        return Download.of("receipt-" + id + ".txt", "text/plain; charset=utf-8",
                out.toString()
                        .getBytes(StandardCharsets.UTF_8));
    }

    private static String usd(double amount) {
        return String.format(Locale.US, "$%,.2f", amount);
    }

}
