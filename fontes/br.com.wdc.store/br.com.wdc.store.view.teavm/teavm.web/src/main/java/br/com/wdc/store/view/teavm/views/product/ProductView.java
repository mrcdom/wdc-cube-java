package br.com.wdc.store.view.teavm.views.product;

import java.io.IOException;

import org.teavm.jso.JSObject;

import br.com.wdc.store.presentation.presenter.restricted.products.ProductScope;
import br.com.wdc.store.view.teavm.app.StoreTeaVMApplication;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.product.ProductSharedView;
import br.com.wdc.store.view.teavm.infra.BrowserFiles;
import br.com.wdc.store.view.teavm.views.AbstractVDomView;

public class ProductView extends AbstractVDomView<ProductScope> {

    private final ProductSharedView shared;

    public ProductView(StoreTeaVMApplication app, ProductScope scope) {
        super("product", app, scope);

        this.shared = new ProductSharedView();
        this.shared.scopeSupplier = () -> scope;
        this.shared.imageResolver = app::resolveImageUrl;
        this.shared.requestUpdate = this::update;
        this.shared.onBack = () -> safeAction("Back", scope.onOpenProducts::run);
        this.shared.onAddToCart = qty -> safeAction("AddToCart", () -> scope.onAddToCart.run(qty));
        this.shared.onChangePrice = price -> safeAction("ChangePrice", () -> scope.onChangePrice.run(price));
        this.shared.onChangeImage = this::changeImage;
    }

    /**
     * The presenter runs in the page: the file is read here, and kept for it with what the browser says of it; the
     * presenter judges the size and the type before it reads, and the server judges the bytes.
     */
    private void changeImage(JSObject file) {
        var name = BrowserFiles.name(file);
        var type = BrowserFiles.type(file);
        var size = (long) BrowserFiles.size(file);
        BrowserFiles.read(file, bytes -> safeAction("ChangeImage", () -> {
            var chosen = this.app.keepClientFile(name, type, size, () -> {
                if (bytes == null) {
                    throw new IOException("the browser could not read " + name);
                }
                return bytes;
            });
            this.scope.onChangeImage.run(chosen);
        }));
    }

    @Override
    protected VNode render() {
        return shared.renderTree();
    }
}
