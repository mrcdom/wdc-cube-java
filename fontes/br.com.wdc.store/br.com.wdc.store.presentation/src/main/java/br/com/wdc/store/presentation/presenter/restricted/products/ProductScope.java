package br.com.wdc.store.presentation.presenter.restricted.products;

import br.com.wdc.framework.cube.ChosenFile;
import br.com.wdc.framework.cube.ErrorProp;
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

    public final Prop<ProductInfo> product = prop("product");
    public final ErrorProp<Message> error = errorProp("error");

    /** Whether the signed-in user may change the price: the screen offers it; the server checks it again. */
    public final Prop<Boolean> priceEditable = prop("priceEditable", false);

    /** Whether the signed-in user may replace the image: the screen offers it; the server checks it again. */
    public final Prop<Boolean> imageEditable = prop("imageEditable", false);

    /** The step the image being sent is at, while it is sent ("Reading the image..."); {@code null} otherwise. */
    public final Prop<Message> imageProgress = prop("imageProgress");

    /**
     * How many times the image was replaced here: its address stays the same, so a view fetches it again when this
     * changes ({@code ?v=<n>}, which the image route ignores, once it is above 0).
     */
    public final Prop<Integer> imageVersion = prop("imageVersion", 0);

    public final EventOf<Integer> onAddToCart = eventOf(2, FormParam.asInt("p.quantity"));
    public final EventOf<String> onChangePrice = eventOf(3, FormParam.asString("p.price"));
    public final Event onOpenProducts = event(1);
    public final EventOf<ChosenFile> onChangeImage = eventOf(4, FormParam.file("p.image"));

}
