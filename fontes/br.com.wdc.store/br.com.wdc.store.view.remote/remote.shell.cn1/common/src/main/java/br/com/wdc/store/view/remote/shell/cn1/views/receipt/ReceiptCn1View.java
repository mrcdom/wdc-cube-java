package br.com.wdc.store.view.remote.shell.cn1.views.receipt;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;

import br.com.wdc.store.view.remote.shell.cn1.StoreCn1RemoteApp;
import br.com.wdc.store.view.remote.shell.cn1.bridge.AbstractCn1View;
import br.com.wdc.store.view.remote.shell.cn1.bridge.BridgeSession;
import br.com.wdc.store.view.remote.shell.cn1.contract.br.com.wdc.framework.cube.DownloadContract;
import br.com.wdc.store.view.remote.shell.cn1.contract.presenter.restricted.receipt.ReceiptScopeContract;
import br.com.wdc.store.view.remote.shell.cn1.contract.presenter.restricted.receipt.structs.ReceiptFormContract;
import br.com.wdc.store.view.remote.shell.cn1.i18n.StoreMessages;
import br.com.wdc.store.view.remote.shell.cn1.i18n.Texts;
import br.com.wdc.store.view.remote.shell.cn1.theme.Fonts;
import br.com.wdc.store.view.remote.shell.cn1.util.Cn1Dom;
import br.com.wdc.store.view.remote.shell.cn1.util.Dates;
import br.com.wdc.store.view.remote.shell.cn1.util.Guard;
import br.com.wdc.store.view.remote.shell.cn1.util.Json;
import br.com.wdc.store.view.remote.shell.cn1.util.Money;
import br.com.wdc.store.view.remote.shell.cn1.util.Px;
import br.com.wdc.store.view.remote.shell.cn1.widgets.BackButton;

/**
 * Purchase receipt (classId {@value ReceiptScope#CLASS_ID}) — mirrors React: green success alert, card with
 * header (icon + title) and the body in a monospaced font with the table (Date, ITEM/QTY/PRICE,
 * items and TOTAL), plus the "Back to products" link.
 */
public class ReceiptCn1View extends AbstractCn1View {

    private final ReceiptScopeContract.ReceiptEmitter send = new ReceiptScopeContract.ReceiptEmitter(sink);

    private static final ReceiptSel sel = ReceiptSel.INSTANCE;


    /**
     * Widths (mm) of the QTY and PRICE columns — shared with {@link ReceiptItemCn1View}. Kept narrow: on a phone the
     * card is about 37 mm wide inside, and the ITEM column takes what is left.
     */
    static final float COL_QTY_W_MM = 8f;
    static final float COL_VALUE_W_MM = 16f;

    private Container successAlert;
    private Consumer<String> dateValue;
    private Consumer<String> total;
    private Container list;
    private final List<ReceiptItemCn1View> items = new ArrayList<>();
    /** The downloads already opened: each is opened once. */
    private final Set<String> opened = new HashSet<>();

    public ReceiptCn1View(String vsid, BridgeSession session, StoreCn1RemoteApp app) {
        super(vsid, session, app);
    }

    @Override
    protected Container build() {
        return Cn1Dom.render(BoxLayout.y(), (dom, r) -> {
            r.setUIID(sel.RECEIPT_PAGE);
            r.setScrollableY(true);

            // green success alert
            dom.boxX(alert -> {
                alert.setUIID(sel.ALERT_SUCCESS);
                dom.label(l -> {
                    l.setUIID(sel.ALERT_SUCCESS_ICON);
                    FontImage.setMaterialIcon(l, FontImage.MATERIAL_CHECK_CIRCLE, 4f);
                });
                dom.label(l -> {
                    l.setUIID(sel.ALERT_SUCCESS_TEXT);
                    l.setText(Texts.text(StoreMessages.RECEIPT_COMPLETED));
                });
                
                successAlert = alert;
            });

            // receipt card
            dom.boxY(card -> {
                card.setUIID(sel.RECEIPT_CARD);

                dom.cardHeader(null, h -> {
                    h.setIcon(FontImage.MATERIAL_RECEIPT);
                    h.setTitle(Texts.text(StoreMessages.RECEIPT_TITLE));
                    h.setSubtitle(Texts.text(StoreMessages.APP_NAME));
                });

                // body (monospaced)
                dom.boxY(body -> {
                    body.setUIID(sel.RECEIPT_BODY);

                    // date
                    dom.border(dateRow -> {
                        dateRow.setUIID(sel.RECEIPT_DATE_ROW);
                        dom.label(BorderLayout.WEST, l -> {
                            l.setUIID(sel.RECEIPT_DATE_LABEL);
                            l.setText(Texts.text(StoreMessages.RECEIPT_DATE));
                            l.getAllStyles().setFont(Fonts.MONO);    
                        });
                        dom.label(BorderLayout.EAST, l -> {
                            l.setUIID(sel.RECEIPT_DATE_VALUE);
                            l.getAllStyles().setFont(Fonts.MONO);
                            dateValue = Guard.text(l);
                        });
                    });

                    // table header
                    dom.border(th -> {
                        th.setUIID(sel.RECEIPT_TABLE_HEADER);
                        dom.label(BorderLayout.CENTER, l -> {
                            l.setUIID(sel.RECEIPT_COL_HEAD);
                            l.setText(Texts.text(StoreMessages.RECEIPT_ITEM));
                            l.getAllStyles().setFont(Fonts.MONO);
                            l.setEndsWith3Points(true);
                        });
                        dom.boxX(BorderLayout.EAST, cols -> {
                            dom.label(l -> {
                                l.setUIID(sel.RECEIPT_COL_HEAD_QTY);
                                l.setText(Texts.text(StoreMessages.RECEIPT_QUANTITY));
                                l.setPreferredW(Px.mm(COL_QTY_W_MM));
                                l.getAllStyles().setFont(Fonts.MONO);    
                            });                            
                            dom.label(l -> {
                                l.setUIID(sel.RECEIPT_COL_HEAD_VALUE);
                                l.setPreferredW(Px.mm(COL_VALUE_W_MM));
                                l.getAllStyles().setFont(Fonts.MONO);
                                l.setText(Texts.text(StoreMessages.RECEIPT_PRICE));
                            });
                        });
                    });

                    // items
                    list = dom.boxY(Cn1Dom.NO_CONTENT);

                    // total
                    dom.border(totalRow -> {
                        totalRow.setUIID(sel.RECEIPT_TOTAL_ROW);
                        Label lbl = dom.label(BorderLayout.WEST, l -> l.setUIID(sel.RECEIPT_TOTAL_LABEL));
                        lbl.setText(Texts.text(StoreMessages.RECEIPT_TOTAL));
                        lbl.getAllStyles().setFont(Fonts.MONO);
                        dom.label(BorderLayout.EAST, l -> {
                            l.setUIID(sel.RECEIPT_TOTAL_VALUE);
                            l.getAllStyles().setFont(Fonts.MONO);
                            total = Guard.text(l);
                        });
                    });
                });

                // back and download
                dom.container(new FlowLayout(Component.LEFT, Component.CENTER), null, actions -> {
                    dom.add(new BackButton(Texts.text(StoreMessages.RECEIPT_BACK_TO_PRODUCTS),
                            () -> send.onOpenProducts()), null);
                    dom.button(b -> {
                        b.setUIID(sel.PRIMARY_BUTTON);
                        b.setText(Texts.text(StoreMessages.RECEIPT_DOWNLOAD));
                        b.addActionListener(e -> send.onDownload());
                    });
                });
            });
        });
    }

    @Override
    public void doUpdate() {
        ReceiptScopeContract.ReceiptState state = new ReceiptScopeContract.ReceiptState(scope());
        Guard.visible(successAlert, Json.isTrue(state.notifySuccess()));

        ReceiptFormContract receipt = state.receipt();
        dateValue.accept(Dates.formatDateTime(receipt != null ? Json.longOf(receipt.date()) : 0L));
        total.accept(Money.format(receipt != null ? Json.doubleOf(receipt.total()) : 0.0));

        syncList(list, receipt != null ? receipt.items() : null, items, ReceiptItemCn1View::new);
        openDownload(state.download());
    }

    /** Opens a download the host offers, once: the device's browser saves or shows it. */
    private void openDownload(DownloadContract download) {
        String url = download != null ? session.downloadUrl(download.json()) : null;
        if (url != null && opened.add(url)) {
            CN.execute(url);
        }
    }
}
