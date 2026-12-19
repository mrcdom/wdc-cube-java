package br.com.wdc.store.api.purchase;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The receipt of a purchase of the signed-in user.
 */
public class ReceiptQuery {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<ReceiptQuery, Outcome>> RUN = new AtomicReference<>(
            ReceiptQuery::remote);

    /**
     * What it answers.
     *
     * @param receipt the receipt
     * @param timing  how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(Receipt receipt, ApiTiming timing) {
    }

    @Schema(description = "The purchase")
    private Long purchaseId;

    /** The purchase. */
    public ReceiptQuery withPurchaseId(Long purchaseId) {
        this.purchaseId = purchaseId;
        return this;
    }

    public Long purchaseId() {
        return purchaseId;
    }

    @Operation(summary = "Reads the receipt of a purchase")
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(ReceiptQuery action, ApiSession session) {
        var reply = HttpCall.current().get("/purchases/{purchaseId}/receipt")
                .path("purchaseId", action.purchaseId)
                .errors(PurchaseStructs.Error.NOT_FOUND)
                .call(session, Receipt.CODEC);
        return new Outcome(reply.body(), reply.timing());
    }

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

    /**
     * A line of a receipt.
     *
     * @param id the line
     * @param description the name of the product
     * @param value what one cost, in US dollars
     * @param quantity how many
     */
    @Schema(description = "A line of a receipt.")
    public record ReceiptLine(
            @Schema(description = "The line") Long id,
            @Schema(description = "The name of the product") String description,
            @Schema(description = "What one cost, in US dollars") Double value,
            @Schema(description = "How many") Integer quantity) {

        public static final JsonCodec<ReceiptLine> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, ReceiptLine value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("id");
                Codecs.LONG.write(out, value.id);
                out.name("description");
                Codecs.STRING.write(out, value.description);
                out.name("value");
                Codecs.DOUBLE.write(out, value.value);
                out.name("quantity");
                Codecs.INTEGER.write(out, value.quantity);
                out.endObject();
            }

            @Override
            public ReceiptLine read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                Long id = null;
                String description = null;
                Double value = null;
                Integer quantity = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "id" -> id = Codecs.LONG.read(in);
                        case "description" -> description = Codecs.STRING.read(in);
                        case "value" -> value = Codecs.DOUBLE.read(in);
                        case "quantity" -> quantity = Codecs.INTEGER.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new ReceiptLine(id, description, value, quantity);
            }
        };

    }
}
