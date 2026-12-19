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
 * <p>
 * A purchase is made once per checkout: the client names each attempt to buy with an id of its own and sends the same
 * id again when it does not know whether the first went through (its answer was lost); the server then answers the
 * purchase that checkout already made, instead of making another.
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

    @Schema(description = "The checkout: its id and the lines to buy")
    private Checkout checkout = new Checkout(null, List.of());

    /** The id of this attempt to buy; the same id is the same purchase. */
    public PurchaseCreate withCheckoutId(String checkoutId) {
        this.checkout = new Checkout(checkoutId, lines());
        return this;
    }

    public String checkoutId() {
        return checkout == null ? null : checkout.checkoutId();
    }

    /** Its lines. */
    public PurchaseCreate withLines(List<PurchaseLine> lines) {
        this.checkout = new Checkout(checkoutId(), lines);
        return this;
    }

    public List<PurchaseLine> lines() {
        return checkout == null ? null : checkout.lines();
    }

    @Operation(summary = "Records a purchase of the signed-in user")
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(PurchaseCreate action, ApiSession session) {
        var reply = HttpCall.current().post("/purchases")
                .body(action.checkout, Checkout.CODEC)
                .errors(PurchaseStructs.Error.INVALID_ITEM, PurchaseStructs.Error.PRODUCT_NOT_FOUND)
                .call(session, Codecs.LONG);
        return new Outcome(reply.body(), reply.timing());
    }

    /**
     * A checkout: the lines to buy, under an id the client chose for this attempt.
     *
     * @param checkoutId the client's id of this checkout, 1 to 64 letters, digits, '-' or '_'
     * @param lines      what to buy
     */
    @Schema(description = "A checkout: the lines to buy, under an id the client chose for this attempt")
    public record Checkout(
            @Schema(description = "The client's id of this checkout, 1 to 64 letters, digits, '-' or '_'; the same id "
                    + "is the same purchase", pattern = Checkout.ID) String checkoutId,
            @Schema(description = "What to buy") List<PurchaseLine> lines) {

        /** What a checkout id may be. */
        public static final String ID = "^[A-Za-z0-9_-]{1,64}$";

        private static final JsonCodec<List<PurchaseLine>> LINES = Codecs.listOf(PurchaseLine.CODEC);

        public static final JsonCodec<Checkout> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, Checkout value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("checkoutId");
                Codecs.STRING.write(out, value.checkoutId);
                out.name("lines");
                LINES.write(out, value.lines);
                out.endObject();
            }

            @Override
            public Checkout read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                String checkoutId = null;
                List<PurchaseLine> lines = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "checkoutId" -> checkoutId = Codecs.STRING.read(in);
                        case "lines" -> lines = LINES.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new Checkout(checkoutId, lines);
            }
        };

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
