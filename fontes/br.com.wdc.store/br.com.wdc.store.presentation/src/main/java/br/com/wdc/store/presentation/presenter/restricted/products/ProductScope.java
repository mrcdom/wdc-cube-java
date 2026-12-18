package br.com.wdc.store.presentation.presenter.restricted.products;

import br.com.wdc.framework.cube.EventOf;
import br.com.wdc.framework.cube.Event;
import br.com.wdc.framework.cube.FormParam;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.presentation.presenter.restricted.products.structs.ProductInfo;

/** What the product page draws ({@link ProductPresenter}): the product and the add-to-cart action. */
public class ProductScope extends Scope {

    public static final String CLASS_ID = "48b693f67410";

    public final Prop<ProductInfo> product = prop();
    public final Prop<Integer> errorCode = prop(0);
    public final Prop<Message> errorMessage = prop();

    public final EventOf<Integer> onAddToCart = eventOf(2, FormParam.asInteger("p.quantity"));
    public final Event onOpenProducts = event(1);

}
