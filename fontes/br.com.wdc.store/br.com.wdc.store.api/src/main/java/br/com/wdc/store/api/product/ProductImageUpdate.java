package br.com.wdc.store.api.product;

import java.util.Set;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionBody;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionParam;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.api.ParamType;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/** Replaces the image of a product (roles ADMIN or MANAGER). */
public final class ProductImageUpdate
        implements ApiAction.Reporting<ProductImageUpdate.Outcome, ProductImageUpdate.Step> {

    /** The roles that may change an image: a user holding any of them may. */
    public static final Set<String> ROLES = Set.of("ADMIN", "MANAGER");

    /** The largest image, in bytes. */
    public static final int MAX_IMAGE = 2 * 1024 * 1024;

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(ApiTiming timing) {
    }

    /** The step the server reached: what it reports while it carries the change out. */
    @Schema(description = "The step the server reached")
    public enum Step {
        /** Checking that the image is a PNG or a JPEG within the size. */
        CHECKING,
        /** Saving it in the product. */
        SAVING;

        public static final JsonCodec<Step> CODEC = Codecs.enumOf(Step::valueOf);
    }

    private final Long productId;
    private final byte[] image;

    public ProductImageUpdate() {
        this(null, null);
    }

    private ProductImageUpdate(Long productId, byte[] image) {
        this.productId = productId;
        this.image = image;
    }

    /** The product. */
    public ProductImageUpdate withProductId(Long productId) {
        return new ProductImageUpdate(productId, image);
    }

    public Long productId() {
        return productId;
    }

    /** The new image: a PNG or a JPEG, of at most {@link #MAX_IMAGE} bytes. */
    public ProductImageUpdate withImage(byte[] image) {
        return new ProductImageUpdate(productId, image);
    }

    public byte[] image() {
        return image;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /** {@code PUT /products/{productId}/image}. */
    public static final class Contract extends ActionContract<ProductImageUpdate, Void, Outcome> {

        private final ActionParam<Long> productId = path("productId", ParamType.LONG, "The product");
        private final ActionBody<NewImage> image = body(NewImage.CODEC, NewImage.class, "The new image");

        private Contract() {
            super(HttpMethod.PUT, "/products/{productId}/image", "product",
                    "Replaces the image of a product (roles ADMIN or MANAGER)", ActionAnswer.none(),
                    Api.Error.FORBIDDEN, ProductStructs.Error.NOT_FOUND, ProductStructs.Error.INVALID_IMAGE);
            reports(Step.CODEC, Step.class, "The step the server reached");
        }

        @Override
        protected void write(ActionRequest request, ProductImageUpdate action) {
            request.set(productId, action.productId());
            request.setBody(image, new NewImage(action.image()));
        }

        @Override
        protected ProductImageUpdate read(ActionRequest request) {
            return new ProductImageUpdate()
                    .withProductId(request.get(productId))
                    .withImage(request.body(image)
                            .image());
        }

        @Override
        protected Outcome outcome(ApiReply<Void> reply) {
            return new Outcome(reply.timing());
        }
    }

    /**
     * A product's new image.
     *
     * @param image a PNG or a JPEG, of at most {@link ProductImageUpdate#MAX_IMAGE} bytes
     */
    @Schema(description = "A product's new image")
    public record NewImage(
            @Schema(description = "A PNG or a JPEG of at most 2 MB (Base64)", format = "byte") byte[] image) {

        public static final JsonCodec<NewImage> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, NewImage value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("image");
                Codecs.BYTES.write(out, value.image);
                out.endObject();
            }

            @Override
            public NewImage read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                byte[] image = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "image" -> image = Codecs.BYTES.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new NewImage(image);
            }
        };

    }

}
