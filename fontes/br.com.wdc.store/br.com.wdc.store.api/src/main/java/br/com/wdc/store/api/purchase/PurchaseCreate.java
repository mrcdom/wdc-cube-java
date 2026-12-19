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
 * Records a purchase of the signed-in user. Each product costs what it costs when the purchase is
 * recorded.
 */
public class PurchaseCreate {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<PurchaseCreate, Outcome>> RUN = new AtomicReference<>(
            PurchaseCreate::remote);

    /**
     * What it answers.
     *
     * @param purchaseId the id of the purchase made
     * @param timing     how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(Long purchaseId, ApiTiming timing) {
    }

    @Schema(description = "The lines of the purchase")
    private List<PurchaseLine> lines = List.of();

    /** Its lines. */
    public PurchaseCreate withLines(List<PurchaseLine> lines) {
        this.lines = lines;
        return this;
    }

    public List<PurchaseLine> lines() {
        return lines;
    }

    @Operation(summary = "Records a purchase of the signed-in user")
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(PurchaseCreate action, ApiSession session) {
        var reply = HttpCall.current().post("/purchases")
                .body(action.lines, Codecs.listOf(PurchaseLine.CODEC))
                .errors(PurchaseStructs.Error.INVALID_ITEM, PurchaseStructs.Error.PRODUCT_NOT_FOUND)
                .call(session, Codecs.LONG);
        return new Outcome(reply.body(), reply.timing());
    }

    /**
     * A line of a purchase to record: a product and how many of it. The price is not
     * sent: a product costs what it costs when the purchase is recorded.
     *
     * @param productId the product
     * @param quantity how many, at least 1
     */
    @Schema(description = "A line of a purchase to record: a product and how many of it. The price is not sent: a product "
            + "costs what it costs when the purchase is recorded.")
    public record PurchaseLine(
            @Schema(description = "The product") Long productId,
            @Schema(description = "How many, at least 1", minimum = "1") Integer quantity) {

        public static final JsonCodec<PurchaseLine> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, PurchaseLine value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("productId");
                Codecs.LONG.write(out, value.productId);
                out.name("quantity");
                Codecs.INTEGER.write(out, value.quantity);
                out.endObject();
            }

            @Override
            public PurchaseLine read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                Long productId = null;
                Integer quantity = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "productId" -> productId = Codecs.LONG.read(in);
                        case "quantity" -> quantity = Codecs.INTEGER.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new PurchaseLine(productId, quantity);
            }
        };

    }
}
