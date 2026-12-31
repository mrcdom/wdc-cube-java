package br.com.wdc.store.presentation.presenter.restricted.receipt;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

import br.com.wdc.framework.cube.Download;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.presentation.Prices;
import br.com.wdc.store.presentation.presenter.restricted.receipt.structs.ReceiptForm;

/**
 * A receipt as a text file, in the user's language: the day as the screen shows it, a line per item, and the total;
 * prices in US dollars, written as the screens write them.
 */
final class ReceiptFile {

    private ReceiptFile() {
    }

    static Download of(ReceiptForm receipt, String language) {
        var out = new StringBuilder();
        out.append(Messages.receiptFileTitle(receipt.purchaseId)
                .in(language))
                .append('\n');
        if (receipt.date != null) {
            out.append(Messages.receiptDate().in(language))
                    .append(' ')
                    .append(StoreMessages.dateText(language, Message.date(receipt.date)))
                    .append('\n');
        }
        out.append('\n')
                .append(String.format(Locale.ROOT, "%-40s %6s %14s%n", Messages.receiptItem().in(language),
                        Messages.receiptQuantity().in(language), Messages.receiptPrice().in(language)));
        if (receipt.items != null) {
            for (var item : receipt.items) {
                out.append(String.format(Locale.ROOT, "%-40s %6d %14s%n", item.description, item.quantity,
                        Prices.usd(item.value)));
            }
        }
        out.append('\n')
                .append(Messages.receiptTotal().in(language))
                .append(' ')
                .append(Prices.usd(receipt.total != null ? receipt.total : 0.0))
                .append('\n');
        return Download.of("receipt-" + receipt.purchaseId + ".txt", "text/plain; charset=utf-8",
                out.toString()
                        .getBytes(StandardCharsets.UTF_8));
    }

}
