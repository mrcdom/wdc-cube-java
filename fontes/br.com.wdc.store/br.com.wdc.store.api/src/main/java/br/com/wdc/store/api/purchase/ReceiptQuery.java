package br.com.wdc.store.api.purchase;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.HttpCall;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The receipt of a purchase of the signed-in user.
 */
public class ReceiptQuery {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<ReceiptQuery, Receipt>> RUN = new AtomicReference<>(
            ReceiptQuery::remote);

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
    public Receipt run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Receipt remote(ReceiptQuery action, ApiSession session) {
        return HttpCall.current().get("/purchases/{purchaseId}/receipt")
                .path("purchaseId", action.purchaseId)
                .errors(PurchaseError.NOT_FOUND)
                .call(session, Receipt.CODEC);
    }

}
