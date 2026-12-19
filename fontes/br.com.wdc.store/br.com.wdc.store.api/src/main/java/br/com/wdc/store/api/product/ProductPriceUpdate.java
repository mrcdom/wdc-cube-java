package br.com.wdc.store.api.product;

import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Changes the price of a product. Only a user with one of {@link #ROLES} may: any other is refused with
 * {@code api.FORBIDDEN}.
 */
public class ProductPriceUpdate {

    /** The roles that may change a price: a user holding any of them may. */
    public static final Set<String> ROLES = Set.of("ADMIN", "MANAGER");

    /** The highest price a product may have, in US dollars. */
    public static final double MAX_PRICE = 1_000_000.0;

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<ProductPriceUpdate, Outcome>> RUN = new AtomicReference<>(
            ProductPriceUpdate::remote);

    /**
     * What it answers.
     *
     * @param product the product, with its new price
     * @param timing  how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(ProductItem product, ApiTiming timing) {
    }

    @Schema(description = "The product")
    private Long productId;

    @Schema(description = "The new price")
    private NewPrice price;

    /** The product. */
    public ProductPriceUpdate withProductId(Long productId) {
        this.productId = productId;
        return this;
    }

    public Long productId() {
        return productId;
    }

    /** The new price, in US dollars. */
    public ProductPriceUpdate withPrice(Double price) {
        this.price = new NewPrice(price);
        return this;
    }

    public Double price() {
        return price == null ? null : price.price();
    }

    @Operation(summary = "Changes the price of a product (roles ADMIN or MANAGER)")
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(ProductPriceUpdate action, ApiSession session) {
        var reply = HttpCall.current().put("/products/{productId}/price")
                .path("productId", action.productId)
                .body(action.price, NewPrice.CODEC)
                .errors(Api.Error.FORBIDDEN, ProductStructs.Error.NOT_FOUND, ProductStructs.Error.INVALID_PRICE)
                .call(session, ProductItem.CODEC);
        return new Outcome(reply.body(), reply.timing());
    }

    /**
     * A product's new price.
     *
     * @param price in US dollars: more than zero, at most {@link ProductPriceUpdate#MAX_PRICE}, in whole cents
     */
    @Schema(description = "A product's new price.")
    public record NewPrice(
            @Schema(description = "In US dollars: more than zero, at most 1000000, in whole cents", minimum = "0.01",
                    maximum = "1000000") Double price) {

        public static final JsonCodec<NewPrice> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, NewPrice value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("price");
                Codecs.DOUBLE.write(out, value.price);
                out.endObject();
            }

            @Override
            public NewPrice read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                Double price = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "price" -> price = Codecs.DOUBLE.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new NewPrice(price);
            }
        };

    }

}
