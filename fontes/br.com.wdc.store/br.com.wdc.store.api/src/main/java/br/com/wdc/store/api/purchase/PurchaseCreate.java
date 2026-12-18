package br.com.wdc.store.api.purchase;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Records a purchase of the signed-in user. Each product costs what it costs when the purchase is
 * recorded.
 */
public class PurchaseCreate {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<PurchaseCreate, Long>> RUN = new AtomicReference<>(
            PurchaseCreate::remote);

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
    public Long run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Long remote(PurchaseCreate action, ApiSession session) {
        return HttpCall.current().post("/purchases")
                .body(action.lines, Codecs.listOf(PurchaseLine.CODEC))
                .errors(PurchaseError.INVALID_ITEM, PurchaseError.PRODUCT_NOT_FOUND)
                .call(session, Codecs.LONG);
    }

}
