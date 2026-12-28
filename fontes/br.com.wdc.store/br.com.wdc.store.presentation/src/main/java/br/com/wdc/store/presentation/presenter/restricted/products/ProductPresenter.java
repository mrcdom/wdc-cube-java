package br.com.wdc.store.presentation.presenter.restricted.products;

import java.util.Objects;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.commons.lang.Spaces;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.AlertSeverity;
import br.com.wdc.framework.cube.ChosenFile;
import br.com.wdc.framework.cube.ClientFileException;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.Delivery;
import br.com.wdc.store.api.product.ProductImageUpdate;
import br.com.wdc.store.api.product.ProductPriceUpdate;
import br.com.wdc.store.api.product.ProductQuery;
import br.com.wdc.store.api.product.ProductStructs;
import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import br.com.wdc.store.i18n.Message;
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

    /**
     * The image being sent: read from the client and saved off the turn of the actions, answered in a turn of its own;
     * it reports each step it reaches.
     */
    private final Delivery.Reporting<ProductImageUpdate, Message> imageUpload = delivery(this::imageReplaced,
            this::imageRefused)
            .reporting(this::imageProgressed);

    // :: Constructor

    public ProductPresenter(StoreApplication app) {
        super(app, new ProductScope());
        this.scope.onOpenProducts.bind(this::onOpenProducts);
        this.scope.onAddToCart.bind(this::onAddToCart);
        this.scope.onChangePrice.bind(this::onChangePrice);
        this.scope.onChangeImage.bind(this::onChangeImage);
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

        // the cart is in memory: adding to it reaches no server
        var kept = app.getCart().addProduct(this.scope.product.get(), quantity);

        new CartKeys(this.app)
                .withQuantityLimited(kept.limited())
                .flip();
    }

    /** Asks first, with the old and the new price: the change goes on only for a yes, on the product it asked about. */
    private void onChangePrice(String typed) {
        var price = priceOf(typed);
        if (price == null) {
            this.errorPriceMalformed();
            LOG.warn("onChangePrice.errorPriceMalformed: {}", typed);
            return;
        }

        this.scope.error.clear();
        var product = this.scope.product.get();
        var productId = product.id;
        this.app.getDialogs()
                .confirm(this, Messages.productChangePriceQuestion(product.name, usd(product.price), usd(price)), yes -> {
                    if (yes) {
                        this.changePrice(productId, price);
                    }
                });
    }

    /** {@code productId}'s price becomes {@code price}, while that product is still on screen; then says so. */
    private void changePrice(long productId, double price) {
        var shown = this.scope.product.get();
        if (shown == null || shown.id != productId) {
            return;
        }
        try {
            var product = this.app.actions()
                    .run(new ProductPriceUpdate()
                            .withProductId(productId)
                            .withPrice(price))
                    .product();
            this.scope.product.set(ProductInfo.of(product));
            this.scope.error.clear();
            this.app.getDialogs()
                    .alert(this, AlertSeverity.SUCCESS,
                            Messages.productPriceChanged(product.name(), usd(product.price())));
        } catch (ApiException caught) {
            if (caught.is(Api.Error.FORBIDDEN)) {
                // The server says the user does not hold the role (a client that was not offered it, or roles changed
                // without ending the session): the screen stops offering it, here and on the next product
                this.scope.priceEditable.set(false);
                this.dropPriceRoles();
            } else if (!caught.is(ProductStructs.Error.INVALID_PRICE) && !caught.is(ProductStructs.Error.NOT_FOUND)
                    && !caught.is(Api.Error.UNAVAILABLE)) {
                throw caught;
            }
            this.errorPriceRefused(caught);
            LOG.warn("onChangePrice.errorPriceRefused: {}", caught.code());
        }
    }

    /**
     * Replaces the product's image with the file the user chose. What the client says of it (its size, its type) only
     * spares a read that would be refused: the bytes are read up to the largest image, and the server judges them.
     */
    private void onChangeImage(ChosenFile file) {
        var product = this.scope.product.get();
        if (file == null || product == null) {
            return;
        }
        if (file.size() > ProductImageUpdate.MAX_IMAGE || !(file.isOfType("image/png") || file.isOfType("image/jpeg"))) {
            this.errorImageInvalid();
            LOG.warn("onChangeImage.errorImageInvalid: {} ({}, {} bytes)", file.name(), file.type(), file.size());
            return;
        }
        this.scope.error.clear();
        var productId = product.id;
        var read = this.app.clientFile(file, ProductImageUpdate.MAX_IMAGE);
        var actions = this.app.actions();
        this.imageUpload.start(progress -> {
            progress.report(Messages.productImageReading());
            var image = read.get();
            if (!progress.wanted()) {
                return null;
            }
            var update = new ProductImageUpdate()
                    .withProductId(productId)
                    .withImage(image);
            // the server's steps come as the presenter's own
            actions.run(update, progress.from(ProductPresenter::messageOf));
            return update;
        });
    }

    /** What the screen says of a step the server reached. */
    private static Message messageOf(ProductImageUpdate.Step step) {
        return switch (step) {
            case CHECKING -> Messages.productImageChecking();
            case SAVING -> Messages.productImageSaving();
        };
    }

    /** The image being sent reached another step. */
    private void imageProgressed(Message step) {
        this.scope.imageProgress.set(step);
    }

    /** The image was saved: says so, if that product is still on screen. */
    private void imageReplaced(ProductImageUpdate update) {
        this.scope.imageProgress.set(null);
        var shown = this.scope.product.get();
        if (update == null || shown == null || shown.id != update.productId()) {
            return;
        }
        this.scope.imageVersion.set(this.scope.imageVersion.get() + 1);
        this.app.getDialogs()
                .alert(this, AlertSeverity.SUCCESS, Messages.productImageChanged(shown.name));
    }

    private void imageRefused(Exception failure) throws Exception {
        this.scope.imageProgress.set(null);
        if (failure instanceof ClientFileException) {
            this.errorImageInvalid();
            LOG.warn("imageRefused.errorImageInvalid: {}", failure.getMessage());
            return;
        }
        if (!(failure instanceof ApiException caught)) {
            throw failure;
        }
        if (caught.is(Api.Error.FORBIDDEN)) {
            this.scope.imageEditable.set(false);
        } else if (!caught.is(ProductStructs.Error.INVALID_IMAGE) && !caught.is(ProductStructs.Error.NOT_FOUND)
                && !caught.is(Api.Error.UNAVAILABLE)) {
            throw caught;
        }
        this.scope.error.set(7, ApiErrorMessages.of(caught));
        LOG.warn("imageRefused: {}", caught.code());
    }

    /** The session's subject no longer holds the roles that change a price, as the server said. */
    private void dropPriceRoles() {
        var subject = this.app.getSubject();
        if (subject != null) {
            subject.setRoles(subject.getRoles()
                    .stream()
                    .filter(role -> !ProductPriceUpdate.ROLES.contains(role))
                    .toList());
        }
    }

    /**
     * {@code amount} as a price reads, in US dollars with two decimals and grouped thousands: {@code $1,234.50}. Beyond
     * what cents in a {@code long} hold (a typed {@code 1e300}), the number as it is.
     */
    static String usd(double amount) {
        if (!Double.isFinite(amount) || Math.abs(amount) >= 1e15) {
            return "$" + amount;
        }
        var cents = Math.round(amount * 100);
        var digits = Long.toString(Math.abs(cents) / 100);
        var whole = new StringBuilder();
        for (var i = 0; i < digits.length(); i++) {
            if (i > 0 && (digits.length() - i) % 3 == 0) {
                whole.append(',');
            }
            whole.append(digits.charAt(i));
        }
        var rest = Math.abs(cents) % 100;
        return (cents < 0 ? "-$" : "$") + whole + "." + (rest < 10 ? "0" : "") + rest;
    }

    /** The price the user typed; {@code null} when it is not a number, or not a finite one ("NaN", "Infinity", "1e400"). */
    private static Double priceOf(String typed) {
        if (Spaces.isBlank(typed)) {
            return null;
        }
        try {
            var price = Double.valueOf(Spaces.strip(typed));
            return Double.isFinite(price) ? price : null;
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
                product = this.app.actions()
                        .run(new ProductQuery()
                                .withProductId(newProductId))
                        .product();
            } catch (ApiException caught) {
                if (caught.is(ProductStructs.Error.NOT_FOUND)) {
                    throw new ProductNotFoundException();
                }
                throw caught;
            }
            this.scope.product.set(ProductInfo.of(product));
        }

        if (initialization) {
            this.scope.error.clear();
            if (this.scope.product.get() == null) {
                throw new AssertionError("Missing Product");
            }
        }
        // Read on every call too: what the user may do is what the session says now
        var subject = this.app.getSubject();
        this.scope.priceEditable.set(subject != null && subject.holdsAny(ProductPriceUpdate.ROLES));
        this.scope.imageEditable.set(subject != null && subject.holdsAny(ProductImageUpdate.ROLES));

        // Read on every call: a reused presenter goes where its parent puts it now, not where it was first put
        keys.showInParent(this.scope);

        return true;
    }

    @Override
    public void publishParameters(CubeIntent intent) {
        new ProductKeys(this.app, intent)
                .withProductId(this.scope.product.get() != null ? this.scope.product.get().id : null);
    }

    // :: Messages

    private void alertCartItemWidthLessThanOneItem() {
        this.scope.error.set(2, Messages.errorCartQuantityAtLeastOne());
    }

    private void errorInvalidQuantity() {
        this.scope.error.set(3, Messages.errorCartQuantityMalformed());
    }

    private void errorPriceMalformed() {
        this.scope.error.set(4, Messages.errorProductPriceMalformed());
    }

    private void errorImageInvalid() {
        this.scope.error.set(6, Messages.errorProductImageInvalid());
    }

    private void errorPriceRefused(ApiException refused) {
        this.scope.error.set(5, ApiErrorMessages.of(refused));
    }

}
