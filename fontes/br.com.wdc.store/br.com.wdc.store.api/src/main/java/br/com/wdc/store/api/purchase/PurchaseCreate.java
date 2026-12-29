package br.com.wdc.store.api.purchase;

import java.util.List;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionBody;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.api.JsonField;
import br.com.wdc.framework.api.JsonRecord;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Records a purchase of the signed-in user. Each product costs what it costs when the purchase is
 * recorded.
 * <p>
 * A purchase is made once per checkout: the client names each attempt to buy with an id of its own and sends the same
 * id again when it does not know whether the first went through (its answer was lost); the server then answers the
 * purchase that checkout already made, instead of making another.
 */
public final class PurchaseCreate implements ApiAction<PurchaseCreate.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    private final String checkoutId;
    private final List<PurchaseLine> lines;

    public PurchaseCreate() {
        this(null, List.of());
    }

    private PurchaseCreate(String checkoutId, List<PurchaseLine> lines) {
        this.checkoutId = checkoutId;
        this.lines = lines;
    }

    /** The id of this attempt to buy; the same id is the same purchase. */
    public PurchaseCreate withCheckoutId(String checkoutId) {
        return new PurchaseCreate(checkoutId, lines);
    }

    public String checkoutId() {
        return checkoutId;
    }

    /** Its lines. */
    public PurchaseCreate withLines(List<PurchaseLine> lines) {
        return new PurchaseCreate(checkoutId, lines);
    }

    public List<PurchaseLine> lines() {
        return lines;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /**
     * What it answers.
     *
     * @param purchaseId the id of the purchase made
     * @param timing     how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(Long purchaseId, ApiTiming timing) {
    }

    /**
     * A checkout: the lines to buy, under an id the client chose for this attempt. The id is required.
     *
     * @param checkoutId the client's id of this checkout, 1 to 64 letters, digits, '-' or '_'
     * @param lines      what to buy
     */
    @Schema(description = "A checkout: the lines to buy, under an id the client chose for this attempt")
    @JsonRecord(what = "the checkout")
    public record Checkout(
            @JsonField(required = true)
            @Schema(description = "The client's id of this checkout, 1 to 64 letters, digits, '-' or '_'; the same id "
                    + "is the same purchase", pattern = Checkout.ID) String checkoutId,
            @Schema(description = "What to buy") List<PurchaseLine> lines) {

        /** What a checkout id may be. */
        public static final String ID = "^[A-Za-z0-9_-]{1,64}$";

        public static final JsonCodec<Checkout> CODEC = PurchaseCreateCheckoutCodec.INSTANCE;

    }

    /**
     * A line of a purchase to record: a product and how many of it. The price is not
     * sent: a product costs what it costs when the purchase is recorded.
     *
     * @param productId the product
     * @param quantity how many, at least 1
     */
    @Schema(description = "A line of a purchase to record: a product and how many of it. The price is not sent: a product "
            + "costs what it costs when the purchase is recorded")
    @JsonRecord(what = PurchaseLine.WHAT)
    public record PurchaseLine(
            @JsonField(required = true)
            @Schema(description = "The product") Long productId,
            @JsonField(required = true)
            @Schema(description = "How many, at least 1", minimum = "1") Integer quantity) {

        /** How a refusal names a line. */
        public static final String WHAT = "a line of the checkout";

        public static final JsonCodec<PurchaseLine> CODEC = PurchaseCreatePurchaseLineCodec.INSTANCE;

    }

    /** {@code POST /purchases}. */
    public static final class Contract extends ActionContract<PurchaseCreate, Long, Outcome> {

        private final ActionBody<Checkout> checkout = body(Checkout.CODEC, Checkout.class,
                "The checkout: its id and the lines to buy");

        private Contract() {
            super(HttpMethod.POST, "/purchases", "purchase",
                    "The caller buys the lines at what each product costs now; a checkout id already bought with "
                            + "answers that purchase",
                    ActionAnswer.of(Codecs.LONG, Long.class), PurchaseStructs.Error.INVALID_ITEM,
                    PurchaseStructs.Error.PRODUCT_NOT_FOUND);
        }

        @Override
        protected void write(ActionRequest request, PurchaseCreate action) {
            request.setBody(checkout, new Checkout(action.checkoutId(), action.lines()));
        }

        @Override
        protected PurchaseCreate read(ActionRequest request) {
            var received = request.body(checkout);
            return new PurchaseCreate()
                    .withCheckoutId(received.checkoutId())
                    .withLines(received.lines());
        }

        @Override
        protected Outcome outcome(ApiReply<Long> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }
}
