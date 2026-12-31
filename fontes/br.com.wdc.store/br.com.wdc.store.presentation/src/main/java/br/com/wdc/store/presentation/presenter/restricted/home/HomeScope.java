package br.com.wdc.store.presentation.presenter.restricted.home;

import java.util.Collections;
import java.util.List;

import br.com.wdc.framework.cube.ErrorProp;
import br.com.wdc.framework.cube.EventOf;
import br.com.wdc.framework.cube.Event;
import br.com.wdc.framework.cube.FormParam;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.presentation.presenter.restricted.home.structs.PurchaseInfo;
import br.com.wdc.store.presentation.presenter.restricted.products.structs.ProductInfo;

/**
 * What the home draws ({@link HomePresenter}): the header, its two panels and the scope of the presenter below. The
 * panels are segments: scopes of their own, with their own views, that exist only inside this one.
 */
public class HomeScope extends Scope {

    public static final String CLASS_ID = "473dbdd7a36a";

    /**
     * The products panel: a segment of the home, with no presenter of its own. The home presenter binds its
     * action; the view layer draws it with the view registered for this class.
     */
    public static class ProductsPanelScope extends Scope {

        public static final String CLASS_ID = "a1b2c3d4e5f6";

        public final Prop<List<ProductInfo>> products = prop("products");

        public final EventOf<Long> onOpenProduct = eventOf(1, FormParam.asLong("p.productId"));

    }

    /** The purchases panel: a segment of the home, like {@link ProductsPanelScope}. */
    public static class PurchasesPanelScope extends Scope {

        public static final String CLASS_ID = "b3c4d5e6f7a8";

        public final Prop<List<PurchaseInfo>> purchases = prop("purchases", Collections.emptyList());
        /** The page shown, counted from 1. */
        public final Prop<Integer> page = prop("page", 1);
        public final Prop<Integer> pageSize = prop("pageSize", -1);
        public final Prop<Integer> totalCount = prop("totalCount", 0);

        public final EventOf<Integer> onPageChange = eventOf(2, FormParam.asInt("p.page"));
        /** The view measured how many rows fit: it says so without the user, and the page does not show itself busy. */
        public final EventOf<Integer> onItemSizeCapacityChanged = silentEventOf(3, FormParam.asInt("p.capacity"));
        public final EventOf<Long> onOpenReceipt = eventOf(1, FormParam.asLong("p.purchaseId"));

    }

    /** The scope of the presenter below (product, cart, receipt), or none for the home's own panels. */
    public final Prop<Scope> content = prop("content");
    public final Prop<ProductsPanelScope> productsPanel = prop("productsPanel");
    public final Prop<PurchasesPanelScope> purchasesPanel = prop("purchasesPanel");
    public final Prop<String> nickName = prop("nickName");
    public final Prop<Integer> cartItemCount = prop("cartItemCount", 0);
    public final ErrorProp<Message> error = errorProp("error");

    public final Event onOpenCart = event(2);
    public final Event onExit = event(1);

}
