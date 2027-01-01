package br.com.wdc.store.domain.product;

import static br.com.wdc.framework.domain.projection.ProjectionValues.PV;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.domain.repository.Repository;

public interface ProductRepository extends Repository<Product, ProductCriteria, Long> {

    AtomicReference<ProductRepository> BEAN = new AtomicReference<>();
    
    @Override
    default Product newProjection() {
        return new Product()
                .withId(PV.i64)
                .withName(PV.str)
                .withPrice(PV.f64)
                .withDescription(PV.str)
                .withImage(null);
    }

    /**
     * Lookup by key: a {@code ProductCriteria} with equality on the primary key, resolved by {@code fetch}.
     *
     * @param projection {@code null} projects {@link #newProjection()} — all the entity's shallow fields.
     * @return the entity, or {@code null} if there is no row with that key.
     */
    @Override
    default Product fetchById(Long productId, Product projection) {
        if (productId == null) {
            return null;
        }

        var found = fetch(new ProductCriteria()
                .withProductId(productId)
                .withProjection(projection != null ? projection : newProjection()), 0, 1);

        return found.isEmpty() ? null : found.get(0);
    }

    /** The product's image, or {@code null} if it has none; {@link #fetchImage(Long, Integer)} with no size. */
    default byte[] fetchImage(Long productId) {
        return fetchImage(productId, null);
    }

    /**
     * The product's image, or {@code null} if it has none; with {@code size}, scaled to that many pixels on its longer
     * side (one already within it, or that is no image, as it is).
     *
     * @throws br.com.wdc.framework.domain.exception.NotFoundException when there is no such product
     * @throws br.com.wdc.framework.domain.exception.InvalidRequestException when {@code size} is below 1
     */
    byte[] fetchImage(Long productId, Integer size);

    boolean updateImage(Long productId, byte[] image);

}
