package br.com.wdc.store.presentation.presenter.restricted.products;

import java.util.Objects;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.ScopeSlot;
import br.com.wdc.store.api.product.ProductStructs;
import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import br.com.wdc.store.api.product.ProductPriceUpdate;
import br.com.wdc.store.api.product.ProductQuery;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.presentation.ApiErrorMessages;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.presentation.exception.ProductNotFoundException;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartKeys;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeKeys;
import br.com.wdc.store.presentation.presenter.restricted.products.structs.ProductInfo;

public class ProductPresenter extends AbstractCubePresenter<StoreApplication, ProductScope> {

    // :: Private Class Fields

    private static final Log LOG = Log.getLogger(ProductPresenter.class);

    // :: Public Instance Fields

    // :: Internal Instance Fields

    private ScopeSlot ownerSlot;

    // :: Constructor

    public ProductPresenter(StoreApplication app) {
        super(app, new ProductScope());
        this.scope.onOpenProducts.bind(this::onOpenProducts);
        this.scope.onAddToCart.bind(this::onAddToCart);
        this.scope.onChangePrice.bind(this::onChangePrice);
    }

    // :: Events

    private void onOpenProducts() {
        new HomeKeys(this.app).flip();
    }

    private void onAddToCart(Integer quantity) {
        if (quantity == null) {
            this.errorInvalidQuantity();
            LOG.warn("onAddToCart.errorInvalidQuantity: {}", this.scope.error.message());
            return;
        }

        if (quantity < 1) {
            this.alertCartItemWidthLessThanOneItem();
            LOG.warn("onAddToCart.alertCartItemWidthLessThanOneItem: {}", this.scope.error.message());
            return;
        }

        try {
            var kept = app.getCart().addProduct(this.scope.product.get(), quantity);

            new CartKeys(this.app)
                    .withQuantityLimited(kept.limited())
                    .flip();
        } catch (ApiException caught) {
            if (!caught.is(Api.Error.UNAVAILABLE)) {
                throw caught;
            }
            this.alertDatabaseNotAvailable();
            LOG.error("onAddToCart: the cart is unavailable", caught);
        }
    }

    private void onChangePrice(String typed) {
        var price = priceOf(typed);
        if (price == null) {
            this.errorPriceMalformed();
            LOG.warn("onChangePrice.errorPriceMalformed: {}", typed);
            return;
        }

        try {
            var product = new ProductPriceUpdate()
                    .withProductId(this.scope.product.get().id)
                    .withPrice(price)
                    .run(this.app.getSession())
                    .product();
            this.scope.product.set(ProductInfo.of(product));
            this.scope.error.clear();
        } catch (ApiException caught) {
            if (caught.is(Api.Error.FORBIDDEN)) {
                // The user lost the role meanwhile: the screen stops offering it
                this.scope.priceEditable.set(false);
            } else if (!caught.is(ProductStructs.Error.INVALID_PRICE) && !caught.is(ProductStructs.Error.NOT_FOUND)
                    && !caught.is(Api.Error.UNAVAILABLE)) {
                throw caught;
            }
            this.errorPriceRefused(caught);
            LOG.warn("onChangePrice.errorPriceRefused: {}", caught.code());
        }
    }

    /** The price the user typed; {@code null} when it is not a number. */
    private static Double priceOf(String typed) {
        if (typed == null || typed.isBlank()) {
            return null;
        }
        try {
            return Double.valueOf(typed.trim());
        } catch (NumberFormatException malformed) {
            return null;
        }
    }

    // :: Cube API

    @Override
    public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
        var keys = new ProductKeys(this.app, intent);
        var oldProductId = this.scope.product.get() != null ? this.scope.product.get().id : null;

        var newProductId = keys.productId() != null ? keys.productId() : oldProductId;
        if (newProductId == null) {
            // No usable id in the address: nothing to show; go to the home, with the intent in transit
            new HomeKeys(this.app, intent).flip();
            return false;
        }

        if (this.scope.product.get() == null || !Objects.equals(newProductId, oldProductId)) {
            ProductItem product;
            try {
                product = new ProductQuery()
                        .withProductId(newProductId)
                        .run(this.app.getSession())
                        .product();
            } catch (ApiException caught) {
                if (caught.is(ProductStructs.Error.NOT_FOUND)) {
                    throw new ProductNotFoundException();
                }
                throw caught;
            }
            this.scope.product.set(ProductInfo.of(product));
        }

        // Read on every call: a reused presenter goes where its parent puts it now, not where it was first put
        this.ownerSlot = keys.parentSlot();
        if (initialization) {

            this.scope.error.clear();
            var subject = this.app.getSubject();
            this.scope.priceEditable.set(subject != null && subject.holdsAny(ProductPriceUpdate.ROLES));
            if (this.scope.product.get() == null) {
                throw new AssertionError("Missing Product");
            }
            this.update();
        }

        this.ownerSlot.setScope(this.scope);

        return true;
    }

    @Override
    public void publishParameters(CubeIntent intent) {
        new ProductKeys(this.app, intent)
                .withProductId(this.scope.product.get() != null ? this.scope.product.get().id : null);
    }

    // :: Messages

    private void alertDatabaseNotAvailable() {
        this.scope.error.set(1, Messages.errorCartUnavailable());
    }

    private void alertCartItemWidthLessThanOneItem() {
        this.scope.error.set(2, Messages.errorCartQuantityAtLeastOne());
    }

    private void errorInvalidQuantity() {
        this.scope.error.set(3, Messages.errorCartQuantityMalformed());
    }

    private void errorPriceMalformed() {
        this.scope.error.set(4, Messages.errorProductPriceMalformed());
    }

    private void errorPriceRefused(ApiException refused) {
        this.scope.error.set(5, ApiErrorMessages.of(refused));
    }

}
