package br.com.wdc.store.api.purchase;

import java.util.List;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The receipt of a purchase of the signed-in user.
 *
 * @param purchaseId the purchase
 * @param date when it was made, in milliseconds since the epoch
 * @param items its lines, in the order they were recorded
 * @param total its total, in US dollars
 */
@Schema(description = "The receipt of a purchase of the signed-in user.")
public record Receipt(
        @Schema(description = "The purchase") Long purchaseId,
        @Schema(description = "When it was made, in milliseconds since the epoch") Long date,
        @Schema(description = "Its lines, in the order they were recorded") List<ReceiptLine> items,
        @Schema(description = "Its total, in US dollars") Double total) {

    public static final JsonCodec<Receipt> CODEC = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, Receipt value) {
            if (value == null) {
                out.nullValue();
                return;
            }
            out.beginObject();
            out.name("purchaseId");
            Codecs.LONG.write(out, value.purchaseId);
            out.name("date");
            Codecs.LONG.write(out, value.date);
            out.name("items");
            Codecs.listOf(ReceiptLine.CODEC).write(out, value.items);
            out.name("total");
            Codecs.DOUBLE.write(out, value.total);
            out.endObject();
        }

        @Override
        public Receipt read(ExtensibleObjectInput in) {
            if (Codecs.isNull(in)) {
                return null;
            }
            Long purchaseId = null;
            Long date = null;
            List<ReceiptLine> items = null;
            Double total = null;
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "purchaseId" -> purchaseId = Codecs.LONG.read(in);
                    case "date" -> date = Codecs.LONG.read(in);
                    case "items" -> items = Codecs.listOf(ReceiptLine.CODEC).read(in);
                    case "total" -> total = Codecs.DOUBLE.read(in);
                    default -> in.skipValue();
                }
            }
            in.endObject();
            return new Receipt(purchaseId, date, items, total);
        }
    };

}
