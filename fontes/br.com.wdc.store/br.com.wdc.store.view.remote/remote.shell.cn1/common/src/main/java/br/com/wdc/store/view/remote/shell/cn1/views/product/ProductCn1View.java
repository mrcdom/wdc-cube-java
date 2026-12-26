package br.com.wdc.store.view.remote.shell.cn1.views.product;

import java.util.function.Consumer;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;

import br.com.wdc.store.view.remote.shell.cn1.StoreCn1RemoteApp;
import br.com.wdc.store.view.remote.shell.cn1.bridge.AbstractCn1View;
import br.com.wdc.store.view.remote.shell.cn1.bridge.BridgeSession;
import br.com.wdc.store.view.remote.shell.cn1.bridge.Cn1ClientFiles;
import br.com.wdc.store.view.remote.shell.cn1.contract.presenter.restricted.products.ProductScopeContract;
import br.com.wdc.store.view.remote.shell.cn1.contract.presenter.restricted.products.structs.ProductInfoContract;
import br.com.wdc.store.view.remote.shell.cn1.i18n.StoreMessages;
import br.com.wdc.store.view.remote.shell.cn1.i18n.Texts;
import br.com.wdc.store.view.remote.shell.cn1.util.Cn1Dom;
import br.com.wdc.store.view.remote.shell.cn1.util.Guard;
import br.com.wdc.store.view.remote.shell.cn1.util.Images;
import br.com.wdc.store.view.remote.shell.cn1.util.Json;
import br.com.wdc.store.view.remote.shell.cn1.util.Money;
import br.com.wdc.store.view.remote.shell.cn1.util.Px;
import br.com.wdc.store.view.remote.shell.cn1.widgets.BackButton;
import br.com.wdc.store.view.remote.shell.cn1.widgets.HtmlText;
import br.com.wdc.store.view.remote.shell.cn1.widgets.QtyStepper;
import br.com.wdc.store.view.remote.shell.cn1.widgets.Slot;

/**
 * Product detail (classId {@value ProductScope#CLASS_ID}) — mirrors the React design: title + divider,
 * description card, a row with price/quantity on the left and image on the right, and the action bar
 * (Back / Add to Cart). The quantity is controlled locally (stepper − value +). Below the quantity, for whoever
 * may change it ({@code priceEditable}), a "New price" field and a "Change price" button.
 */
public class ProductCn1View extends AbstractCn1View {

    private final ProductScopeContract.ProductEmitter send = new ProductScopeContract.ProductEmitter(sink);

    private static final ProductSel sel = ProductSel.INSTANCE;

    // Dimensions in mm (density-independent) — see util.Px.
    private static final float DETAIL_MM = 28f;
    private static final float DIVIDER_H_MM = 0.6f;
    /** Side (mm) of the +/- quantity buttons — avoids the Button's huge minimum height. */
    private static final float QTY_BTN_MM = 8f;

    private Consumer<String> name;
    private Consumer<String> price;
    private Label image;
    private QtyStepper stepper;
    private Container priceEdit;
    private TextField newPrice;
    private HtmlText description;
    private Slot rowSlot;
    private Container priceQty;
    private Container imageBox;
    /** The "Replace image" button, shown when the user may ({@code imageEditable}). */
    private Component imageEdit;
    /** The step the image being sent is at ({@code imageProgress}), shown in place of the button meanwhile. */
    private Label imageProgress;
    private Consumer<String> imageProgressText;
    private Boolean builtExpanded;
    private long currentId = -1;
    private int currentVersion;
    private String lastHtml = "";
    private int quantity = 1;

    public ProductCn1View(String vsid, BridgeSession session, StoreCn1RemoteApp app) {
        super(vsid, session, app);
    }

    @Override
    protected Container build() {
        // pieces reused in both modes (fields bound here); the arrangement is decided in doUpdate
        imageBox = buildImageBox();
        priceQty = buildPriceQty();
        Container root = Cn1Dom.render(BoxLayout.y(), (dom, r) -> {
            r.setScrollableY(true);
            r.setUIID(sel.PRODUCT_PAGE);
            dom.label(l -> {
                l.setUIID(sel.PRODUCT_TITLE);
                name = Guard.text(l);
            });
            Label divider = dom.label(l -> l.setUIID(sel.PRODUCT_DIVIDER));
            divider.setPreferredH(Px.mm(DIVIDER_H_MM));

            // description card
            dom.boxY(card -> {
                card.setUIID(sel.PRODUCT_DESC_CARD);
                description = dom.add(new HtmlText(sel.PRODUCT_DESC_TEXT), null);
            });

            // price/quantity + image — arrangement (side by side vs stacked) decided in layout()
            rowSlot = dom.slot();
            rowSlot.setUIID(sel.PRODUCT_PRICE_IMAGE_ROW);

            // actions: Back + Add to Cart
            dom.container(new FlowLayout(Component.CENTER, Component.CENTER), null, actions -> {
                dom.add(new BackButton(Texts.text(StoreMessages.PRODUCT_BACK),
                        () -> send.onOpenProducts()), null);
                dom.button(b -> {
                    b.setUIID(sel.PRIMARY_BUTTON);
                    b.setText(Texts.text(StoreMessages.PRODUCT_ADD_TO_CART));
                    b.addActionListener(e -> addToCart());
                    FontImage.setMaterialIcon(b, FontImage.MATERIAL_ADD_SHOPPING_CART, 3.5f);
                });
            });
        });
        updateQty();
        return root;
    }

    /**
     * Arranges price/qty + image according to the mode: side by side when expanded; stacked (image on top)
     * when compact, otherwise the sum of the widths cuts the image on a phone. Re-mounts only on a mode
     * switch, reusing the pieces (preserves the quantity chosen in the stepper).
     */
    private void layout() {
        boolean expanded = app.isExpanded();
        if (builtExpanded != null && builtExpanded.booleanValue() == expanded) {
            return;
        }
        builtExpanded = Boolean.valueOf(expanded);
        rowSlot.mount(Cn1Dom.render(new FlowLayout(Component.CENTER, Component.CENTER), (dom, w) -> {
            if (expanded) {
                dom.boxX(group -> {
                    dom.add(priceQty, null);
                    dom.add(imageBox, null);
                });
            } else {
                dom.boxY(stack -> {
                    dom.add(imageBox, null);
                    dom.add(priceQty, null);
                });
            }
        }));
    }

    /** Product image box (gradient background), centered. */
    private Container buildImageBox() {
        return Cn1Dom.render(BoxLayout.yCenter(), (dom, box) -> {
            box.setUIID(sel.PRODUCT_IMAGE_BOX);
            image = dom.label(l -> { });
            imageEdit = dom.button(b -> {
                b.setUIID(sel.PRIMARY_BUTTON);
                b.setText(Texts.text(StoreMessages.PRODUCT_CHANGE_IMAGE));
                b.addActionListener(e -> changeImage());
            });
            Guard.visible(imageEdit, false);
            imageProgress = dom.label(l -> l.setUIID(sel.PRODUCT_IMAGE_PROGRESS));
            imageProgressText = Guard.text(imageProgress);
            Guard.visible(imageProgress, false);
        });
    }

    /** Price badge + "Qty: − value +" row + the price editor (hidden unless {@code priceEditable}). The qty uses BoxLayout.x (centers vertically, like the
     *  cart stepper); the outer FlowLayout centers it horizontally. */
    private Container buildPriceQty() {
        return Cn1Dom.render(new FlowLayout(Component.CENTER, Component.CENTER), (dom, priceWrap) -> {
            dom.boxY(priceCol -> {
                dom.label(l -> {
                    l.setUIID(sel.PRODUCT_PRICE_BADGE);
                    price = Guard.text(l);
                });
                dom.container(new FlowLayout(Component.CENTER, Component.CENTER), null, qtyWrap -> {
                    dom.boxX(qtyRow -> {
                        dom.label(l -> {
                            l.setUIID(sel.QTY_LABEL);
                            l.setText(Texts.text(StoreMessages.CART_QUANTITY));
                        });
                        stepper = dom.add(new QtyStepper(QTY_BTN_MM,
                                () -> changeQty(-1), () -> changeQty(1)), null);
                    });
                });
                priceEdit = dom.container(new FlowLayout(Component.CENTER, Component.CENTER), null, editWrap -> {
                    dom.boxX(editRow -> {
                        newPrice = dom.textField(tf -> {
                            tf.setHint(Texts.text(StoreMessages.PRODUCT_NEW_PRICE));
                            tf.setConstraint(TextArea.DECIMAL);
                            tf.setDoneListener(e -> changePrice()); // Enter in the field changes the price
                        });
                        dom.button(b -> {
                            b.setUIID(sel.PRIMARY_BUTTON);
                            b.setText(Texts.text(StoreMessages.PRODUCT_CHANGE_PRICE));
                            b.addActionListener(e -> changePrice());
                        });
                    });
                });
                Guard.visible(priceEdit, false);
            });
        });
    }

    private void changeQty(int delta) {
        int next = quantity + delta;
        if (next >= 1) {
            quantity = next;
            updateQty();
        }
    }

    private void updateQty() {
        stepper.setValue(quantity);
    }

    private void addToCart() {
        send.onAddToCart(quantity);
    }

    private void changePrice() {
        send.onChangePrice(newPrice.getText());
    }

    /** The user picks an image of the gallery; the session keeps its path until the host reads it. */
    private void changeImage() {
        CN.openGallery(e -> {
            Object picked = e != null ? e.getSource() : null;
            if (picked instanceof String) {
                String path = (String) picked;
                String type = path.toLowerCase().endsWith(".png") ? "image/png" : "image/jpeg";
                send.onChangeImage(Cn1ClientFiles.Chosen.ofPath(path, type));
            }
        }, CN.GALLERY_IMAGE);
    }

    @Override
    public void doUpdate() {
        ProductScopeContract.ProductState state = new ProductScopeContract.ProductState(scope());
        showError(state.error()); // the presenter's error, if any, as a toast
        layout(); // adapts the price/image arrangement to the mode (re-mounts only on a switch)

        ProductInfoContract p = state.product();
        long id = p != null ? p.id() : 0L;
        Integer replaced = state.imageVersion();
        int version = replaced != null ? replaced.intValue() : 0;
        if (id != currentId || version != currentVersion) {
            currentId = id;
            currentVersion = version;
            image.setIcon(Images.product(id, version, Px.mm(DETAIL_MM)));
        }
        name.accept(p != null ? Json.text(p.name()) : "");
        price.accept(Money.format(p != null ? p.price() : 0.0));
        Guard.visible(priceEdit, Json.isTrue(state.priceEditable()));
        String step = textOf(state.imageProgress());
        imageProgressText.accept(step);
        Guard.visible(imageProgress, !step.isEmpty());
        Guard.visible(imageEdit, step.isEmpty() && Json.isTrue(state.imageEditable()));
        String html = p != null ? Json.text(p.description()) : "";
        if (!html.equals(lastHtml)) {
            lastHtml = html;
            description.setHtml(html);
        }
    }
}
