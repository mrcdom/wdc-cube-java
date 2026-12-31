package br.com.wdc.store.test.presentation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.ZoneId;

import org.junit.Test;

import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.store.domain.purchase.PurchaseRepository;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.presentation.Prices;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.mock.viewimpl.HomeViewMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.mock.viewimpl.ReceiptViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;

/**
 * The receipt as a file: the day as the screen shows it, in the client's time zone, and the prices as the screens write
 * them, in the user's language.
 */
public class ReceiptFileTest extends BasePresentationTest {

    private static final String LANGUAGE = StoreMessages.Language.PT_BR.tag();

    private ReceiptViewMock openTheReceipt(ZoneId zone) {
        this.app.setClientLocale(new ClientLocale(LANGUAGE, zone.getId()));
        new LoginKeys(this.app).flip();
        var login = LoginViewMock.cast(this.app.viewOf(this.app.getRootView().scope.content.get()));
        login.scope.userName.set("admin");
        login.scope.onEnter.run("admin", "admin");
        var home = HomeViewMock.cast(this.app.viewOf(this.app.getRootView().scope.content.get()));
        home.getPurchasesPanelScope().onOpenReceipt.run(DBReset.ADMIN_SECOND_PURCHASE_ID);
        return ReceiptViewMock.cast(this.app.viewOf(home.scope.content.get()));
    }

    private String fileOf(ReceiptViewMock receipt) throws Exception {
        receipt.scope.onDownload.run();
        return new String(receipt.scope.download.get()
                .content(), StandardCharsets.UTF_8);
    }

    @Test
    public void theFile_showsTheScreensDay_inTheClientsZone() throws Exception {
        var zone = ZoneId.of("Pacific/Kiritimati");
        var receipt = openTheReceipt(zone);
        var day = PurchaseRepository.BEAN.get()
                .fetchById(DBReset.ADMIN_SECOND_PURCHASE_ID, null)
                .buyDate()
                .atZoneSameInstant(zone)
                .toLocalDate();
        assertEquals(day, receipt.scope.receipt.get().date);

        var file = fileOf(receipt);

        assertTrue(file, file.contains(Messages.receiptDate()
                .in(LANGUAGE) + " " + StoreMessages.dateText(LANGUAGE, Message.date(day))));
    }

    @Test
    public void theFile_writesThePricesAsTheScreens() throws Exception {
        var receipt = openTheReceipt(ZoneId.of("UTC"));

        var file = fileOf(receipt);

        assertTrue(file, file.startsWith(Messages.receiptFileTitle(DBReset.ADMIN_SECOND_PURCHASE_ID)
                .in(LANGUAGE)));
        for (var item : receipt.scope.receipt.get().items) {
            assertTrue(file, file.contains(Prices.usd(item.value)));
        }
        assertTrue(file, file.contains(Messages.receiptTotal()
                .in(LANGUAGE) + " " + Prices.usd(receipt.scope.receipt.get().total)));
    }

    @Test
    public void aPrice_readsInDollars_negativesWithTheSignFirst() {
        assertEquals("$1,234.50", Prices.usd(1234.5));
        assertEquals("-$5.00", Prices.usd(-5));
        assertEquals("$0.05", Prices.usd(0.049));
    }

}
