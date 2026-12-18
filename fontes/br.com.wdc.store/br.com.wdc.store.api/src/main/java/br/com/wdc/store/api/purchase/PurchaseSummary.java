package br.com.wdc.store.api.purchase;

import java.util.List;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A purchase in the list of the signed-in user's purchases.
 *
 * @param id the purchase
 * @param date when it was made, in milliseconds since the epoch
 * @param total its total, in US dollars
 * @param items the names of its products
 */
@Schema(description = "A purchase in the list of the signed-in user's purchases.")
public record PurchaseSummary(
        @Schema(description = "The purchase") Long id,
        @Schema(description = "When it was made, in milliseconds since the epoch") Long date,
        @Schema(description = "Its total, in US dollars") Double total,
        @Schema(description = "The names of its products") List<String> items) {

    public static final JsonCodec<PurchaseSummary> CODEC = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, PurchaseSummary value) {
            if (value == null) {
                out.nullValue();
                return;
            }
            out.beginObject();
            out.name("id");
            Codecs.LONG.write(out, value.id);
            out.name("date");
            Codecs.LONG.write(out, value.date);
            out.name("total");
            Codecs.DOUBLE.write(out, value.total);
            out.name("items");
            Codecs.listOf(Codecs.STRING).write(out, value.items);
            out.endObject();
        }

        @Override
        public PurchaseSummary read(ExtensibleObjectInput in) {
            if (Codecs.isNull(in)) {
                return null;
            }
            Long id = null;
            Long date = null;
            Double total = null;
            List<String> items = null;
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "id" -> id = Codecs.LONG.read(in);
                    case "date" -> date = Codecs.LONG.read(in);
                    case "total" -> total = Codecs.DOUBLE.read(in);
                    case "items" -> items = Codecs.listOf(Codecs.STRING).read(in);
                    default -> in.skipValue();
                }
            }
            in.endObject();
            return new PurchaseSummary(id, date, total, items);
        }
    };

}
