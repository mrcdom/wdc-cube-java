package br.com.wdc.store.api.impl.product;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.store.api.product.ProductImageUpdate;
import br.com.wdc.store.api.product.ProductStructs;
import br.com.wdc.store.domain.product.ProductRepository;

/**
 * Replaces a product's image, for a user holding one of {@link ProductImageUpdate#ROLES}. The role is checked first, so
 * a user who may not change images learns nothing about the product either. The image is checked by its bytes, never
 * by the name or the type the client gives: a PNG or a JPEG signature, and the size.
 */
public final class ProductImageUpdateImpl implements ApiCall<ProductImageUpdate, Void> {

    private final ApiContext context;

    private final ProductRepository products;

    public ProductImageUpdateImpl(ApiContext context) {
        // who may do it is decided before anything is read
        context.requireRole(ProductImageUpdate.ROLES);
        this.context = context;
        this.products = ProductRepository.BEAN.get();
    }

    @Override
    public Void run(ProductImageUpdate action) {
        var progress = this.context.progress(action);
        progress.report(ProductImageUpdate.Step.CHECKING);
        if (!isValid(action.image())) {
            throw new ApiException(ProductStructs.Error.INVALID_IMAGE);
        }
        progress.report(ProductImageUpdate.Step.SAVING);
        if (!this.products.updateImage(action.productId(), action.image())) {
            throw new ApiException(ProductStructs.Error.NOT_FOUND);
        }
        return null;
    }

    /** At most the largest image, and a PNG or a JPEG by its first bytes. */
    static boolean isValid(byte[] image) {
        if (image == null || image.length < 4 || image.length > ProductImageUpdate.MAX_IMAGE) {
            return false;
        }
        return isPng(image) || isJpeg(image);
    }

    private static boolean isPng(byte[] b) {
        return (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
    }

    private static boolean isJpeg(byte[] b) {
        return (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
    }

}
