package br.com.wdc.store.api.impl.purchase;

import br.com.wdc.framework.api.server.ApiRegistry;

/** The implementation of each action of the purchases subject; {@code StoreApiImpls} registers them all. */
public final class PurchaseApiImpls {

    private PurchaseApiImpls() {
        // prevent instantiation
    }

    /** Registers each action of the subject with its implementation. A new action of the subject goes here. */
    public static ApiRegistry register(ApiRegistry registry) {
        return registry
                .register(br.com.wdc.store.api.purchase.PurchaseCreate.CONTRACT, new PurchaseCreateImpl())
                .register(br.com.wdc.store.api.purchase.PurchasesPageQuery.CONTRACT, new PurchasesPageQueryImpl())
                .register(br.com.wdc.store.api.purchase.ReceiptQuery.CONTRACT, new ReceiptQueryImpl());
    }

}
