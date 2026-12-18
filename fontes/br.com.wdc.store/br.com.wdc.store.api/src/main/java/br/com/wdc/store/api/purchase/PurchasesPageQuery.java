package br.com.wdc.store.api.purchase;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.HttpCall;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A page of the signed-in user's purchases, the most recent first.
 */
public class PurchasesPageQuery {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<PurchasesPageQuery, PurchasePage>> RUN = new AtomicReference<>(
            PurchasesPageQuery::remote);

    @Schema(description = "The page, from 0", minimum = "0")
    private Integer page;

    @Schema(description = "How many purchases a page has", minimum = "1")
    private Integer pageSize;

    /** The page, from 0. */
    public PurchasesPageQuery withPage(Integer page) {
        this.page = page;
        return this;
    }

    /** How many purchases a page has. */
    public PurchasesPageQuery withPageSize(Integer pageSize) {
        this.pageSize = pageSize;
        return this;
    }

    public Integer page() {
        return page;
    }

    public Integer pageSize() {
        return pageSize;
    }

    @Operation(summary = "Lists the signed-in user's purchases")
    public PurchasePage run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static PurchasePage remote(PurchasesPageQuery action, ApiSession session) {
        return HttpCall.current().get("/purchases")
                .query("page", action.page)
                .query("pageSize", action.pageSize)
                .call(session, PurchasePage.CODEC);
    }

}
