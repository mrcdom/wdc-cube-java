package br.com.wdc.store.view.vaadin.impl;

import java.util.Objects;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.IntegerField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.upload.Upload;
import com.vaadin.flow.server.streams.UploadHandler;

import br.com.wdc.store.api.product.ProductImageUpdate;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.presentation.presenter.restricted.products.ProductScope;
import br.com.wdc.store.view.vaadin.AbstractViewVaadin;
import br.com.wdc.store.view.vaadin.StoreVaadinApplication;
import br.com.wdc.store.view.vaadin.util.I18n;
import br.com.wdc.store.view.vaadin.util.ResourceCatalog;
import br.com.wdc.store.view.vaadin.util.VaadinDom;

public class ProductViewVaadin extends AbstractViewVaadin<ProductScope> {

    private boolean notRendered = true;
    private Span nameElm1;
    private Span nameElm2;
    private String nameOldValue;
    private com.vaadin.flow.component.html.Image imageElm;
    private String imageOldValue;
    private Integer imageVersionOldValue;
    private Span priceElm;
    private double priceOldValue;
    private IntegerField quantityElm;
    private Div priceEditElm;
    private Upload imageUploadElm;
    /** The step the image being sent is at, below the upload. */
    private Span imageProgressElm;
    private TextField newPriceElm;
    private Div descriptionElm;
    private String descriptionOldValue;

    public ProductViewVaadin(StoreVaadinApplication app, ProductScope scope) {
        super("product", app, scope, new VerticalLayout());
    }

    @Override
    public void recreate() {
        this.element = new VerticalLayout();
        this.notRendered = true;
        this.nameElm1 = null;
        this.nameElm2 = null;
        this.nameOldValue = null;
        this.imageElm = null;
        this.imageOldValue = null;
        this.imageVersionOldValue = null;
        this.priceElm = null;
        this.priceOldValue = 0;
        this.quantityElm = null;
        this.priceEditElm = null;
        this.newPriceElm = null;
        this.imageUploadElm = null;
        this.imageProgressElm = null;
        this.descriptionElm = null;
        this.descriptionOldValue = null;
    }

    @Override
    public void doUpdate() {
        if (this.notRendered) {
            VaadinDom.render((VerticalLayout) this.element, this::initialRender);
            this.notRendered = false;
        }

        if (!Objects.equals(this.nameOldValue, this.scope.product.get().name)) {
            this.nameElm1.setText(this.scope.product.get().name);
            this.nameElm2.setText(this.scope.product.get().name);
            this.nameOldValue = this.scope.product.get().name;
        }

        // the image's path stays the same when it is replaced: a new version sets a new resource, fetched again
        if (!Objects.equals(this.imageOldValue, this.scope.product.get().image)
                || !Objects.equals(this.imageVersionOldValue, this.scope.imageVersion.get())) {
            this.imageElm.setSrc(ResourceCatalog.getImageResource(this.scope.product.get().image));
            this.imageOldValue = this.scope.product.get().image;
            this.imageVersionOldValue = this.scope.imageVersion.get();
        }

        if (this.priceOldValue != this.scope.product.get().price) {
            this.priceElm.setText(I18n.price(this.scope.product.get().price));
            this.priceOldValue = this.scope.product.get().price;
            // A new price is the change made: the field starts empty again
            this.newPriceElm.clear();
        }

        this.priceEditElm.setVisible(Boolean.TRUE.equals(this.scope.priceEditable.get()));
        this.imageUploadElm.setVisible(Boolean.TRUE.equals(this.scope.imageEditable.get()));
        var imageStep = this.scope.imageProgress.get();
        this.imageProgressElm.setText(imageStep != null ? text(imageStep) : "");
        this.imageProgressElm.setVisible(imageStep != null);

        if (!Objects.equals(this.descriptionOldValue, this.scope.product.get().description)) {
            this.descriptionElm.getElement().setProperty("innerHTML",
                    this.scope.product.get().description != null ? this.scope.product.get().description : "");
            this.descriptionOldValue = this.scope.product.get().description;
        }

        if (this.scope.error.isSet()) {
            Notification.show(text(this.scope.error.message()), 5000, Notification.Position.TOP_CENTER)
                    .addThemeVariants(NotificationVariant.LUMO_ERROR);
            // Consumed while drawing: a redraw now would take the message away
            this.scope.error.setSilently(null);
        }
    }

    private void initialRender(VaadinDom dom, VerticalLayout pane0) {
        pane0.addClassName("product-form");
        pane0.setMaxWidth("900px");
        pane0.setPadding(true);
        pane0.setSpacing(false);

        // Product name
        dom.h3(h -> {
            this.nameElm1 = new Span();
            this.nameElm2 = new Span();
            this.nameElm2.setText(this.scope.product.get().name);
            this.nameElm1.setText(this.scope.product.get().name);
            h.add(this.nameElm2);
            h.getStyle().set("margin", "var(--lumo-space-xs) 0");
        });

        // Row: info panel + image
        dom.div(row -> {
            row.addClassName("product-info-row");
            row.getStyle()
                    .set("display", "flex")
                    .set("flex-direction", "row")
                    .set("align-items", "center")
                    .set("margin-top", "var(--lumo-space-s)")
                    .set("gap", "var(--lumo-space-l)");

            // Left panel: price + qty + button (uses Div to avoid Shadow DOM)
            var infoPanel = new Div();
            infoPanel.getStyle()
                    .set("display", "flex")
                    .set("flex-direction", "column")
                    .set("align-items", "flex-start")
                    .set("justify-content", "center")
                    .set("flex", "0 1 auto");
            row.add(infoPanel);

            this.priceElm = new Span();
            this.priceElm.addClassName("lbl-price-val");
            this.priceElm.setText(I18n.price(this.scope.product.get().price));
            this.priceOldValue = this.scope.product.get().price;
            infoPanel.add(this.priceElm);

            this.priceEditElm = new Div();
            this.priceEditElm.addClassName("price-edit-row");
            this.priceEditElm.getStyle()
                    .set("display", "flex")
                    .set("flex-direction", "row")
                    .set("align-items", "baseline")
                    .set("gap", "var(--lumo-space-s)")
                    .set("margin-top", "var(--lumo-space-s)");
            this.priceEditElm.setVisible(Boolean.TRUE.equals(this.scope.priceEditable.get()));
            infoPanel.add(this.priceEditElm);

            this.newPriceElm = new TextField();
            this.newPriceElm.setPlaceholder(text(StoreMessages.PRODUCT_NEW_PRICE));
            this.newPriceElm.addClassName("fld-new-price");
            this.newPriceElm.setId("product-new-price");
            this.priceEditElm.add(this.newPriceElm);

            var changePriceBtn = new com.vaadin.flow.component.button.Button(
                    text(StoreMessages.PRODUCT_CHANGE_PRICE));
            changePriceBtn.setId("product-change-price");
            changePriceBtn.addClickListener(e -> safeAction("Change price", this::emitChangePrice));
            this.priceEditElm.add(changePriceBtn);

            var actionRow = new com.vaadin.flow.component.orderedlayout.HorizontalLayout();
            actionRow.setAlignItems(FlexComponent.Alignment.BASELINE);
            actionRow.setPadding(false);
            actionRow.setSpacing(true);
            actionRow.getStyle().set("margin-top", "var(--lumo-space-s)");
            infoPanel.add(actionRow);

            this.quantityElm = new IntegerField();
            this.quantityElm.setLabel(text(StoreMessages.VAADIN_QUANTITY));
            this.quantityElm.setValue(1);
            this.quantityElm.setMin(1);
            this.quantityElm.setStepButtonsVisible(true);
            this.quantityElm.addClassName("fld-quantity");
            actionRow.add(this.quantityElm);

            var addBtn = new com.vaadin.flow.component.button.Button(text(StoreMessages.PRODUCT_ADD_TO_CART));
            addBtn.setIcon(VaadinIcon.CART.create());
            addBtn.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
            addBtn.addClickListener(e -> safeAction("Add to cart", this::emitBuyClicked));
            actionRow.add(addBtn);

            // Right: product image
            this.imageElm = new com.vaadin.flow.component.html.Image();
            this.imageElm.setSrc(ResourceCatalog.getImageResource(this.scope.product.get().image));
            this.imageOldValue = this.scope.product.get().image;
            this.imageVersionOldValue = this.scope.imageVersion.get();
            this.imageElm.getStyle()
                    .set("flex", "0 0 auto")
                    .set("width", "240px")
                    .set("height", "240px")
                    .set("object-fit", "contain")
                    .set("padding", "var(--lumo-space-s)");
            row.add(this.imageElm);

            // Below the price: the image the user may replace (imageEditable)
            var ui = UI.getCurrent();
            this.imageUploadElm = new Upload(UploadHandler.inMemory((metadata, bytes) -> ui.access(() -> safeAction(
                    "Change image", () -> this.scope.onChangeImage.run(this.app.keepClientFile(metadata.fileName(),
                            metadata.contentType(), bytes.length, () -> bytes))))));
            this.imageUploadElm.setId("product-change-image");
            this.imageUploadElm.setAcceptedFileTypes("image/png", "image/jpeg");
            this.imageUploadElm.setMaxFiles(1);
            this.imageUploadElm.setMaxFileSize(ProductImageUpdate.MAX_IMAGE);
            this.imageUploadElm.setUploadButton(new com.vaadin.flow.component.button.Button(
                    text(StoreMessages.PRODUCT_CHANGE_IMAGE), VaadinIcon.PICTURE.create()));
            this.imageUploadElm.setDropAllowed(false);
            this.imageUploadElm.setVisible(Boolean.TRUE.equals(this.scope.imageEditable.get()));
            infoPanel.add(this.imageUploadElm);

            this.imageProgressElm = new Span();
            this.imageProgressElm.setId("product-image-progress");
            this.imageProgressElm.getStyle()
                    .set("color", "var(--lumo-secondary-text-color)")
                    .set("font-size", "var(--lumo-font-size-s)");
            this.imageProgressElm.setVisible(false);
            infoPanel.add(this.imageProgressElm);
        });

        // Description label
        dom.span(label -> {
            label.setText(text(StoreMessages.VAADIN_DESCRIPTION));
            label.getStyle()
                    .set("color", "var(--lumo-secondary-text-color)")
                    .set("font-weight", "600")
                    .set("font-size", "var(--lumo-font-size-s)")
                    .set("margin-top", "var(--lumo-space-s)");
        });

        // Description content - expands to fill available space
        dom.div(descDiv -> {
            descDiv.addClassName("description");
            descDiv.setWidthFull();
            this.descriptionElm = descDiv;
            if (this.scope.product.get().description != null) {
                descDiv.getElement().setProperty("innerHTML", this.scope.product.get().description);
            }
            this.descriptionOldValue = this.scope.product.get().description;
        });

        // Back button - bottom
        dom.button(button -> {
            button.setText(text(StoreMessages.RECEIPT_BACK_TO_PRODUCTS));
            button.setIcon(VaadinIcon.ARROW_LEFT.create());
            button.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            button.addClassName("back-button");
            button.getStyle().set("margin-top", "var(--lumo-space-m)");
            button.addClickListener(e -> safeAction("Open products", this.scope.onOpenProducts::run));
        });
    }

    private void emitBuyClicked() {
        var quantity = this.quantityElm.getValue();
        if (quantity == null || quantity < 1) {
            quantity = 1;
        }
        this.scope.onAddToCart.run(quantity);
    }

    private void emitChangePrice() {
        this.scope.onChangePrice.run(this.newPriceElm.getValue());
    }
}
