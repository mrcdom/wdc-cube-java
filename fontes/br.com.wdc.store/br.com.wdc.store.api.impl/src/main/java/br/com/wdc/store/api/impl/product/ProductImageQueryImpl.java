package br.com.wdc.store.api.impl.product;

import java.util.Map;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.framework.domain.exception.NotFoundException;
import br.com.wdc.store.api.product.ProductStructs;
import br.com.wdc.store.api.product.ProductImageQuery;
import br.com.wdc.store.domain.product.ProductRepository;

/** The catalog's pictures are public. */
public final class ProductImageQueryImpl implements ApiImpl<ProductImageQuery, byte[]> {

    @Override
    public byte[] run(ProductImageQuery action, ApiContext context) {
        if (action.productId() == null) {
            throw new ApiException(Api.Error.INVALID_INPUT, "productId is required", Map.of());
        }
        byte[] image;
        try {
            image = ProductRepository.BEAN.get().fetchImage(action.productId());
        } catch (NotFoundException noProduct) {
            throw new ApiException(ProductStructs.Error.NOT_FOUND);
        }
        if (image == null) {
            throw new ApiException(ProductStructs.Error.NOT_FOUND);
        }
        return image;
    }

}
