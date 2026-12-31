package br.com.wdc.store.presentation.presenter.restricted.cart;

import java.util.Collections;
import java.util.List;

import br.com.wdc.framework.cube.ErrorProp;
import br.com.wdc.framework.cube.EventOf;
import br.com.wdc.framework.cube.Event;
import br.com.wdc.framework.cube.FormParam;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.ScopesProp;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.store.i18n.Message;

/** What the cart draws ({@link CartPresenter}): one row per item, each a segment of its own, and the total. */
public class CartScope extends Scope {

    public static final String CLASS_ID = "7eb485e5f843";

    /**
     * A row of the cart: a segment with its own view and its own actions, bound to its item — the row does not
     * send the product id back, it is the item.
     */
    public static class CartItemScope extends Scope {

        public static final String CLASS_ID = "c8a1f0e2b7d4";

        public final Prop<Long> id = prop("id");
        public final Prop<String> name = prop("name");
        public final Prop<String> image = prop("image");
        public final Prop<Double> price = prop("price", 0.0);
        public final Prop<Integer> quantity = prop("quantity", 0);

        public final Event onRemove = event(1);
        public final EventOf<Integer> onModifyQuantity = eventOf(2, FormParam.asInt("p.quantity"));

    }

    /** The rows, in the cart's order; changing a quantity redraws only its row (and the total). */
    public final ScopesProp<CartItemScope> rows = scopes("rows");
    public final Prop<Double> total = prop("total", 0.0);
    public final ErrorProp<Message> error = errorProp("error");

    public final Event onBuy = event(1);
    public final Event onOpenProducts = event(3);

}
