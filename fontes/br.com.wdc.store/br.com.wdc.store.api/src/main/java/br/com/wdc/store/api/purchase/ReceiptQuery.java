package br.com.wdc.store.api.purchase;

import java.util.List;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionParam;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.api.JsonField;
import br.com.wdc.framework.api.JsonRecord;
import br.com.wdc.framework.api.ParamType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The receipt of a purchase of the signed-in user.
 */
public final class ReceiptQuery implements ApiAction<ReceiptQuery.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    private final Long purchaseId;

    public ReceiptQuery() {
        this(null);
    }

    private ReceiptQuery(Long purchaseId) {
        this.purchaseId = purchaseId;
    }

    /** The purchase. */
    public ReceiptQuery withPurchaseId(Long purchaseId) {
        return new ReceiptQuery(purchaseId);
    }

    public Long purchaseId() {
        return purchaseId;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /**
     * What it answers.
     *
     * @param receipt the receipt
     * @param timing  how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(Receipt receipt, ApiTiming timing) {
    }

    /**
     * The receipt of a purchase of the signed-in user.
     *
     * @param purchaseId the purchase
     * @param purchasedAt when it was made, in milliseconds since the epoch (UTC)
     * @param lines its lines, in the order they were recorded
     * @param total its total, in US dollars
     */
    @Schema(description = "The receipt of a purchase of the signed-in user")
    @JsonRecord
    public record Receipt(
            @Schema(description = "The purchase's id") Long purchaseId,
            @Schema(description = "When it was made, in milliseconds since the epoch (UTC)") Long purchasedAt,
            @Schema(description = "Its lines, in the order they were recorded") List<ReceiptLine> lines,
            @Schema(description = "What it cost, in US dollars: the sum over its lines of price times quantity")
            Double total) {

        public static final JsonCodec<Receipt> CODEC = ReceiptQueryReceiptCodec.INSTANCE;

    }

    /**
     * A line of a receipt.
     *
     * @param id the line
     * @param productName the name of the product
     * @param price what one cost, in US dollars
     * @param quantity how many
     */
    @Schema(description = "A line of a receipt: what was bought, at what it cost then")
    @JsonRecord
    public record ReceiptLine(
            @Schema(description = "The line's id") Long id,
            @JsonField(omitNull = true)
            @Schema(description = "The product's name; absent when it has none") String productName,
            @Schema(description = "What one unit cost, in US dollars") Double price,
            @Schema(description = "How many units") Integer quantity) {

        public static final JsonCodec<ReceiptLine> CODEC = ReceiptQueryReceiptLineCodec.INSTANCE;

    }

    /** {@code GET /purchases/{purchaseId}/receipt}. */
    public static final class Contract extends ActionContract<ReceiptQuery, Receipt, Outcome> {

        private final ActionParam<Long> purchaseId = path("purchaseId", ParamType.LONG, "The purchase");

        private Contract() {
            super(HttpMethod.GET, "/purchases/{purchaseId}/receipt", "purchase",
                    "The receipt of one of the caller's purchases",
                    ActionAnswer.of(Receipt.CODEC, Receipt.class), PurchaseStructs.Error.NOT_FOUND);
        }

        @Override
        protected void write(ActionRequest request, ReceiptQuery action) {
            request.set(purchaseId, action.purchaseId());
        }

        @Override
        protected ReceiptQuery read(ActionRequest request) {
            return new ReceiptQuery()
                    .withPurchaseId(request.get(purchaseId));
        }

        @Override
        protected Outcome outcome(ApiReply<Receipt> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }
}
