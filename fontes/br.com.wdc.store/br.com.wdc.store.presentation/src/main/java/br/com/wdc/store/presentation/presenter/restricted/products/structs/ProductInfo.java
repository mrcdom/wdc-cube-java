package br.com.wdc.store.presentation.presenter.restricted.products.structs;

import java.io.Serializable;
import java.util.Optional;

import br.com.wdc.store.api.product.ProductStructs.ProductItem;

public class ProductInfo implements Serializable {

    private static final long serialVersionUID = 4135464659947783296L;

    public long id;
    public String image;
    public String name;
    public String description;
    public double price;
    
    /** The product as the screens show it; {@code description} is {@code null} when it was not read (the lists). */
    public static ProductInfo of(ProductItem product) {
        if (product == null) {
            return null;
        }

        var item = new ProductInfo();
        item.id = Optional.ofNullable(product.id()).orElse(-1L);
        item.name = product.name();
        item.price = Optional.ofNullable(product.price()).orElse(0.0);
        item.description = product.description();
        item.image = "image/product/" + item.id + ".png";
        return item;
    }

}
