package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

import br.com.wdc.framework.commons.locale.ClientLocale;

/** The application has the client's language and time zone, is told when they change, and has a clock in that zone. */
public class ClientLocaleTest {

    static final class LocaleApp extends CubePlaceTest.TestApp {

        final List<String> changes = new ArrayList<>();

        @Override
        protected void clientLocaleChanged(ClientLocale previous) {
            changes.add(previous + " -> " + clientLocale());
        }
    }

    @Test
    public void untold_theClientsLocaleIsUnknown_andTheClockIsTheSystemsZone() {
        var app = new LocaleApp();

        assertEquals(ClientLocale.UNKNOWN, app.clientLocale());
        assertEquals(ZoneId.systemDefault(), app.clock()
                .getZone());
    }

    @Test
    public void aChange_isToldOnce_andAValueToldAloneKeepsTheOther() {
        var app = new LocaleApp();

        app.setClientLocale(new ClientLocale("pt-BR", "America/Sao_Paulo"));
        app.setClientLocale(new ClientLocale("pt-BR", "America/Sao_Paulo"));
        app.setClientLocale(new ClientLocale("it-IT", null));

        assertEquals(new ClientLocale("it-IT", "America/Sao_Paulo"), app.clientLocale());
        assertEquals(List.of("ClientLocale[language=null, timeZone=null] -> "
                + "ClientLocale[language=pt-BR, timeZone=America/Sao_Paulo]",
                "ClientLocale[language=pt-BR, timeZone=America/Sao_Paulo] -> "
                        + "ClientLocale[language=it-IT, timeZone=America/Sao_Paulo]"),
                app.changes);
        assertEquals(ZoneId.of("America/Sao_Paulo"), app.clock()
                .getZone());
    }

    @Test
    public void anActionInProgress_seesTheLanguageItStartedWith() throws Exception {
        var app = new LocaleApp();
        var started = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var seen = new ArrayList<ClientLocale>();
        var action = new Thread(() -> app.runAction(() -> {
            seen.add(app.clientLocale());
            started.countDown();
            try {
                finish.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread()
                        .interrupt();
            }
            seen.add(app.clientLocale());
        }));
        action.start();
        assertTrue(started.await(5, TimeUnit.SECONDS));

        var told = new Thread(() -> app.setClientLocale(new ClientLocale("pt-BR", null)));
        told.start();
        Thread.sleep(100);
        assertEquals("the change waits for the action's turn", ClientLocale.UNKNOWN, app.clientLocale());

        finish.countDown();
        action.join(5000);
        told.join(5000);
        assertEquals(List.of(ClientLocale.UNKNOWN, ClientLocale.UNKNOWN), seen);
        assertEquals(new ClientLocale("pt-BR", null), app.clientLocale());
        assertEquals(1, app.changes.size());
    }

    @Test
    public void aZoneThatIsNone_leavesTheClockInTheSystemsZone() {
        var app = new LocaleApp();

        app.setClientLocale(new ClientLocale(null, "Mars/Olympus"));

        assertEquals(ZoneId.systemDefault(), app.clock()
                .getZone());
    }

    @Test
    public void aFixedClock_keepsItsInstant_inTheClientsZone_untilTakenAway() {
        var app = new LocaleApp();
        var fixed = Clock.fixed(Instant.parse("2026-12-25T12:00:00Z"), ZoneOffset.UTC);

        app.setClock(fixed);
        app.setClientLocale(new ClientLocale(null, "Asia/Tokyo"));
        assertEquals(fixed.instant(), app.clock()
                .instant());
        assertEquals("the zone is the client's, as in production", ZoneId.of("Asia/Tokyo"), app.clock()
                .getZone());

        app.setClock(null);
        assertEquals(ZoneId.of("Asia/Tokyo"), app.clock()
                .getZone());
    }
}
