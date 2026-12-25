package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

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
    public void aZoneThatIsNone_leavesTheClockInTheSystemsZone() {
        var app = new LocaleApp();

        app.setClientLocale(new ClientLocale(null, "Mars/Olympus"));

        assertEquals(ZoneId.systemDefault(), app.clock()
                .getZone());
    }

    @Test
    public void aFixedClock_isTheApplicationsUntilTakenAway() {
        var app = new LocaleApp();
        var fixed = Clock.fixed(Instant.parse("2026-12-25T12:00:00Z"), ZoneOffset.UTC);

        app.setClock(fixed);
        app.setClientLocale(new ClientLocale(null, "Asia/Tokyo"));
        assertSame(fixed, app.clock());

        app.setClock(null);
        assertEquals(ZoneId.of("Asia/Tokyo"), app.clock()
                .getZone());
    }
}
