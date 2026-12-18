package br.com.wdc.store.api.purchase;

import java.util.List;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A page of the signed-in user's purchases, the most recent first.
 *
 * @param items the purchases of the page
 * @param page the page, from 0
 * @param totalPages how many pages there are
 * @param totalItems how many purchases there are
 */
@Schema(description = "A page of the signed-in user's purchases, the most recent first.")
public record PurchasePage(
        @Schema(description = "The purchases of the page") List<PurchaseSummary> items,
        @Schema(description = "The page, from 0") Integer page,
        @Schema(description = "How many pages there are") Integer totalPages,
        @Schema(description = "How many purchases there are") Long totalItems) {

    public static final JsonCodec<PurchasePage> CODEC = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, PurchasePage value) {
            if (value == null) {
                out.nullValue();
                return;
            }
            out.beginObject();
            out.name("items");
            Codecs.listOf(PurchaseSummary.CODEC).write(out, value.items);
            out.name("page");
            Codecs.INTEGER.write(out, value.page);
            out.name("totalPages");
            Codecs.INTEGER.write(out, value.totalPages);
            out.name("totalItems");
            Codecs.LONG.write(out, value.totalItems);
            out.endObject();
        }

        @Override
        public PurchasePage read(ExtensibleObjectInput in) {
            if (Codecs.isNull(in)) {
                return null;
            }
            List<PurchaseSummary> items = null;
            Integer page = null;
            Integer totalPages = null;
            Long totalItems = null;
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "items" -> items = Codecs.listOf(PurchaseSummary.CODEC).read(in);
                    case "page" -> page = Codecs.INTEGER.read(in);
                    case "totalPages" -> totalPages = Codecs.INTEGER.read(in);
                    case "totalItems" -> totalItems = Codecs.LONG.read(in);
                    default -> in.skipValue();
                }
            }
            in.endObject();
            return new PurchasePage(items, page, totalPages, totalItems);
        }
    };

}
