package br.com.wdc.store.api;

import java.util.List;

import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.store.api.product.ProductListQuery;
import br.com.wdc.store.api.product.ProductImageUpdate;
import br.com.wdc.store.api.product.ProductPriceUpdate;
import br.com.wdc.store.api.product.ProductPricesQuery;
import br.com.wdc.store.api.product.ProductQuery;
import br.com.wdc.store.api.purchase.PurchaseCreate;
import br.com.wdc.store.api.purchase.PurchasesPageQuery;
import br.com.wdc.store.api.purchase.ReceiptQuery;
import br.com.wdc.store.api.session.SessionQuery;
import br.com.wdc.store.api.session.SessionRenew;
import br.com.wdc.store.api.session.SessionResume;
import br.com.wdc.store.api.session.SignIn;
import br.com.wdc.store.api.session.SignInChallenge;
import br.com.wdc.store.api.session.SignOut;

/**
 * The WDC Store's actions: what its presenters ask of the server, and nothing else. A package per subject holds its
 * actions and its {@code XxxStructs}; a structure only one action uses is nested in it.
 * <p>
 * Each action is for the user who calls it — the one the session says, never one a request names —, and answers
 * structures of its own, with the fields its screen shows. Their implementations are the server's
 * ({@code store.api.impl}), which checks at start that it does each of these and no other.
 */
public final class StoreApi {

    /** The most rows a list action answers: the cap the server's reads have (its {@code RowCap.MAX_ROWS}). */
    public static final int MAX_ROWS = 1000;

    /** Every action, for the server to serve and to check it does each. */
    public static final List<ActionContract<?, ?, ?>> ALL = List.of(
            ProductListQuery.CONTRACT,
            ProductPricesQuery.CONTRACT,
            ProductQuery.CONTRACT,
            ProductPriceUpdate.CONTRACT,
            ProductImageUpdate.CONTRACT,
            PurchasesPageQuery.CONTRACT,
            ReceiptQuery.CONTRACT,
            PurchaseCreate.CONTRACT,
            SignInChallenge.CONTRACT,
            SignIn.CONTRACT,
            SessionResume.CONTRACT,
            SessionRenew.CONTRACT,
            SignOut.CONTRACT,
            SessionQuery.CONTRACT);

    private StoreApi() {
        // prevent instantiation
    }

}
