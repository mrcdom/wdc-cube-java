package br.com.wdc.store.view.teavm.commons.views.product;

import static br.com.wdc.store.view.teavm.commons.Swc.spActionButton;
import static br.com.wdc.store.view.teavm.commons.Swc.spButton;
import static br.com.wdc.store.view.teavm.commons.Swc.spDivider;
import static br.com.wdc.store.view.teavm.commons.Swc.spTextField;
import static br.com.wdc.store.view.teavm.commons.VNode.clsx;
import static br.com.wdc.store.view.teavm.commons.VNode.div;
import static br.com.wdc.store.view.teavm.commons.VNode.h5;
import static br.com.wdc.store.view.teavm.commons.VNode.img;
import static br.com.wdc.store.view.teavm.commons.VNode.input;
import static br.com.wdc.store.view.teavm.commons.VNode.span;

import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import org.teavm.jso.JSBody;
import org.teavm.jso.JSObject;
import org.teavm.jso.dom.events.Event;
import org.teavm.jso.dom.events.EventListener;
import org.teavm.jso.dom.html.HTMLInputElement;

import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.presentation.presenter.restricted.products.ProductScope;
import br.com.wdc.store.view.teavm.commons.I18n;
import br.com.wdc.store.view.teavm.commons.SelComponents;
import br.com.wdc.store.view.teavm.commons.SelIcons;
import br.com.wdc.store.view.teavm.commons.SelUtility;
import br.com.wdc.store.view.teavm.commons.SharedVDomView;
import br.com.wdc.store.view.teavm.commons.VNode;

/**
 * Shared Product detail view. Has local quantity state.
 */
public class ProductSharedView extends SharedVDomView {

    @SuppressWarnings({"java:S1214", "static-access"})
    private interface Sel {
        SelUtility u = SelUtility.INSTANCE;
        SelComponents c = SelComponents.INSTANCE;
        SelIcons icon = SelIcons.INSTANCE;

        String ROOT = u.PAGE_SCROLL_ROOT;
        String WRAPPER = u.PAGE_WRAPPER;
        String HIDDEN = u.HIDDEN;
        String TITLE = "product-title";
        String DIVIDER = "product-divider";
        String DESC_CARD = "product-desc-card";
        String DESC_TEXT = "product-desc-text";
        String PRICE_IMAGE_ROW = "product-price-image-row";
        String PRICE_COL = "product-price-col";
        String PRICE_BADGE = "product-price-badge";
        String QTY_ROW = "product-qty-row";
        String QTY_LABEL = "product-qty-label";
        String QTY_VALUE = "product-qty-value";
        String PRICE_EDIT_ROW = "product-price-edit-row";
        String PRICE_FIELD = "product-price-field";
        String IMAGE_BOX = "product-image-box";
        String IMAGE = "product-image";
        String IMAGE_CHANGE = "product-image-change";
        String IMAGE_CHANGE_LABEL = "product-image-change-label";
        String IMAGE_PROGRESS = "product-image-progress";
        String ACTIONS_ROW = "product-actions-row";
        String ICON_ADD_CART = clsx(icon.BAG_PLUS, u.MR_6);
        String ERROR_VISIBLE = clsx(c.ALERT_ERROR, u.MT_12);
        String ERROR_ICON = clsx(icon.EXCLAMATION_CIRCLE, c.ALERT_ERROR_ICON);
        String ERROR_TEXT = c.ALERT_ERROR_TEXT;
    }

    // -- External bindings --

    public Supplier<ProductScope> scopeSupplier;
    public Runnable onBack;
    public Consumer<Integer> onAddToCart;
    /** Sends the typed new price. */
    public Consumer<String> onChangePrice;
    /** Sends the image the user chose: the browser's {@code File}. */
    public Consumer<JSObject> onChangeImage;
    public UnaryOperator<String> imageResolver = path -> "/" + path;
    public Runnable requestUpdate;

    // -- Local state --

    private int quantity = 1;
    private String currentDescription = "";
    private HTMLInputElement newPriceField;
    /** The price the new-price field was last seen with: a different one is the change made, and empties it. */
    private double fieldPrice = Double.NaN;

    // -- Stable event listeners --

    private final EventListener<Event> onDecrement = evt -> {
        if (this.quantity > 1) {
            this.quantity--;
            requestUpdate.run();
        }
    };
    private final EventListener<Event> onIncrement = evt -> {
        this.quantity++;
        requestUpdate.run();
    };
    private final EventListener<Event> backListener = evt -> onBack.run();
    private final EventListener<Event> addToCartListener = evt -> onAddToCart.accept(this.quantity);
    private final EventListener<Event> changePriceListener = evt -> onChangePrice
            .accept(this.newPriceField != null ? this.newPriceField.getValue() : "");

    private final EventListener<Event> changeImageListener = evt -> {
        var file = takeFile(evt.getTarget());
        if (file != null) {
            onChangeImage.accept(file);
        }
    };

    /** The file an input of type file holds, emptied so that the same file may be chosen again; {@code null} for none. */
    @JSBody(params = "input", script = "var f = input.files && input.files[0]; input.value = ''; return f || null;")
    private static native JSObject takeFile(JSObject input);

    // -- Render --

    @Override
    public VNode render() {
        var scope = scopeSupplier.get();
        var errorMessage = I18n.text(scope.error.message());
        var showError = !errorMessage.isEmpty();

        String name = "";
        String image = "";
        String price = "";
        String description = "";
        if (scope.product.get() != null) {
            var p = scope.product.get();
            name = p.name != null ? p.name : "";
            image = p.image != null ? imageResolver.apply(p.image) : "";
            // the image's address stays the same when it is replaced: ?v= makes it another, fetched again
            var version = scope.imageVersion.get();
            if (!image.isEmpty() && version != null && version > 0) {
                image += "?v=" + version;
            }
            price = p.price > 0 ? I18n.price(p.price) : "";
            description = p.description != null ? p.description : "";
        }

        final String descRef = description;
        final double priceValue = scope.product.get() != null ? scope.product.get().price : 0;
        var priceEditable = Boolean.TRUE.equals(scope.priceEditable.get());
        var imageEditable = Boolean.TRUE.equals(scope.imageEditable.get());
        var imageProgress = scope.imageProgress.get();
        if (!priceEditable) {
            this.newPriceField = null;
            this.fieldPrice = Double.NaN;
        }

        // @formatter:off
        return div(Sel.ROOT).children(
          div(Sel.WRAPPER).children(
            h5(Sel.TITLE).text(name),
            spDivider("s").cls(Sel.DIVIDER),
            // Description card
            div(Sel.DESC_CARD).children(
              div(Sel.DESC_TEXT)
                .ref(el -> {
                    if (!descRef.equals(this.currentDescription)) {
                        el.setInnerHTML(descRef);
                        this.currentDescription = descRef;
                    }
                })),
            // Price + Image row
            div(Sel.PRICE_IMAGE_ROW).children(
              div(Sel.PRICE_COL).children(
                span(Sel.PRICE_BADGE).text(price),
                div(Sel.QTY_ROW).children(
                  span(Sel.QTY_LABEL).text(I18n.text(StoreMessages.CART_QUANTITY)),
                  spActionButton("s")
                    .children(span(SelIcons.DASH))
                    .on("click", onDecrement),
                  span(Sel.QTY_VALUE).text(String.valueOf(this.quantity)),
                  spActionButton("s")
                    .children(span(SelIcons.PLUS))
                    .on("click", onIncrement)),
                div(Sel.PRICE_EDIT_ROW).children(
                  spTextField(I18n.text(StoreMessages.PRODUCT_NEW_PRICE))
                    .attr("id", "product-new-price")
                    .cls(Sel.PRICE_FIELD)
                    .ref(el -> {
                        this.newPriceField = (HTMLInputElement) el;
                        if (this.fieldPrice != priceValue) {
                            if (!Double.isNaN(this.fieldPrice)) {
                                this.newPriceField.setValue("");
                            }
                            this.fieldPrice = priceValue;
                        }
                    }),
                  spButton("secondary", "m")
                    .attr("id", "product-change-price")
                    .children(span().text(I18n.text(StoreMessages.PRODUCT_CHANGE_PRICE)))
                    .on("click", changePriceListener))
                  .when(priceEditable)),
              div(Sel.IMAGE_BOX).children(
                img().attr("alt", name).attr("src", image).cls(Sel.IMAGE),
                VNode.el("label").cls(Sel.IMAGE_CHANGE).children(
                  input("file")
                    .attr("id", "product-change-image")
                    .attr("accept", "image/png,image/jpeg")
                    .attr("hidden", "")
                    .on("change", changeImageListener),
                  span(Sel.IMAGE_CHANGE_LABEL).text(I18n.text(StoreMessages.PRODUCT_CHANGE_IMAGE)))
                  .when(imageEditable && imageProgress == null),
                span(Sel.IMAGE_PROGRESS)
                  .attr("id", "product-image-progress")
                  .text(imageProgress != null ? I18n.text(imageProgress) : "")
                  .when(imageProgress != null))),
            // Action buttons row
            div(Sel.ACTIONS_ROW).children(
              spActionButton()
                .children(span(SelIcons.ARROW_LEFT), span().text(" " + I18n.text(StoreMessages.PRODUCT_BACK)))
                .on("click", backListener),
              spButton("accent", "l")
                .children(span(Sel.ICON_ADD_CART), span().text(I18n.text(StoreMessages.PRODUCT_ADD_TO_CART)))
                .on("click", addToCartListener))),
          // Error
          div(showError ? Sel.ERROR_VISIBLE : Sel.HIDDEN).children(
            span(Sel.ERROR_ICON),
            span(Sel.ERROR_TEXT).text(errorMessage)));
        // @formatter:on
    }
}
