package br.com.wdc.store.view.remote.shell.cn1.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;
import java.util.TimeZone;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import br.com.wdc.store.view.remote.shell.cn1.util.Dates;

/**
 * The shell's language choice from device locales, presenter messages from the bridge wire map, and dates in
 * the catalog's patterns of each language.
 */
class TextsTest {

    @AfterEach
    void backToDefault() {
        Texts.useLanguage(null);
    }

    @Test
    void deviceLocalesMapToCatalogLanguages() {
        assertEquals("pt-BR", StoreMessages.language("pt_BR"));
        assertEquals("pt-BR", StoreMessages.language("pt_PT"));
        assertEquals("pt-BR", StoreMessages.language("pt"));
        assertEquals("en-US", StoreMessages.language("en_GB"));
        assertEquals("en-US", StoreMessages.language("fr_FR"));
        assertEquals("en-US", StoreMessages.language(""));
        assertEquals("en-US", StoreMessages.language(null));
    }

    @Test
    void wireMessageIsTranslatedWithItsArgs() {
        Map<String, Object> args = new HashMap<>();
        args.put("seconds", "30");
        Map<String, Object> wire = new HashMap<>();
        wire.put("key", StoreMessages.ERROR_SIGNIN_TOO_MANY_SECONDS);
        wire.put("args", args);

        Texts.useLanguage("pt-BR");
        assertEquals("Muitas tentativas de entrada sem sucesso. Tente de novo em 30 s.", Texts.message(wire));

        Texts.useLanguage("en-US");
        assertEquals("Too many failed sign-ins. Try again in 30 s.", Texts.message(wire));
    }

    @Test
    void wireMessageWithoutArgsOrKey() {
        Map<String, Object> wire = new HashMap<>();
        wire.put("key", StoreMessages.ERROR_SIGNIN_UNRECOGNIZED);
        assertEquals("Username or password not recognized!", Texts.message(wire));
        assertEquals("", Texts.message(null));
        assertEquals("", Texts.message(new HashMap<String, Object>()));
    }

    @Test
    void datesFollowTheLanguagePatterns() {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(2026, Calendar.MARCH, 7, 14, 5);
        long afternoon = c.getTimeInMillis();
        c.set(2026, Calendar.MARCH, 7, 0, 30);
        long midnight = c.getTimeInMillis();

        Texts.useLanguage("en-US");
        assertEquals("03/07/2026", Dates.formatDate("2026-03-07"));
        assertEquals("03/07/2026 2:05 PM", Dates.formatDateTime(afternoon));
        assertEquals("03/07/2026 12:30 AM", Dates.formatDateTime(midnight));
        assertEquals("Date unavailable", Dates.formatDate(null));

        Texts.useLanguage("pt-BR");
        assertEquals("07/03/2026", Dates.formatDate("2026-03-07"));
        assertEquals("07/03/2026 14:05", Dates.formatDateTime(afternoon));
        assertEquals("07/03/2026 00:30", Dates.formatDateTime(midnight));
        assertEquals(StoreMessages.text("pt-BR", StoreMessages.FORMAT_DATE_UNAVAILABLE), Dates.formatDateTime(0));
    }

    @Test
    void typedArgumentsFollowTheLanguage() {
        TimeZone zone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"));
        try {
            assertEquals("1,234,567.25", StoreMessages.numberText("en-US", "1234567.25"));
            assertEquals("1.234.567,25", StoreMessages.numberText("pt-BR", "1234567.25"));
            assertEquals("-3", StoreMessages.numberText("pt-BR", "-3"));
            assertEquals("12/18/2026", StoreMessages.dateText("en-US", "2026-12-18"));
            assertEquals("18/12/2026", StoreMessages.dateText("pt-BR", "2026-12-18"));
            assertEquals("12/18/2026 10:40 AM", StoreMessages.dateTimeText("en-US", "2026-12-18T13:40:00Z"));
            assertEquals("18/12/2026 10:40", StoreMessages.dateTimeText("pt-BR", "2026-12-18T13:40:00.250Z"));
            assertEquals("18/12/2026 23:40", StoreMessages.dateTimeText("pt-BR", "2026-12-18T23:40:00-03:00"));
        } finally {
            TimeZone.setDefault(zone);
        }
        assertEquals("12a", StoreMessages.numberText("en-US", "12a"));
        assertEquals("2026-02-30", StoreMessages.dateText("en-US", "2026-02-30"));
        assertEquals("2026-12-18 13:40", StoreMessages.dateTimeText("en-US", "2026-12-18 13:40"));
    }

    @Test
    void wireMessageWithANestedMessage() {
        Map<String, Object> nestedArgs = new HashMap<>();
        nestedArgs.put("seconds", "1500");
        Map<String, Object> nested = new HashMap<>();
        nested.put("key", StoreMessages.ERROR_SIGNIN_TOO_MANY_SECONDS);
        nested.put("args", nestedArgs);
        Map<String, Object> args = new HashMap<>();
        args.put("cause", nested);
        Map<String, Object> wire = new HashMap<>();
        wire.put("key", StoreMessages.ERROR_UNEXPECTED_WITH_CAUSE);
        wire.put("args", args);

        Texts.useLanguage("en-US");
        assertEquals("An unexpected error occurred: Too many failed sign-ins. Try again in 1,500 s.", Texts.message(wire));
        Texts.useLanguage("pt-BR");
        assertEquals("Ocorreu um erro inesperado: Muitas tentativas de entrada sem sucesso. Tente de novo em 1.500 s.",
                Texts.message(wire));
    }

    @Test
    void theDeviceTag_isTheLanguageAndTheCountry() {
        assertEquals("pt-BR", Texts.tagOf("pt", "BR"));
        assertEquals("pt_BR", Texts.tagOf("pt", "pt_BR"));
        assertEquals("en", Texts.tagOf("en", null));
        assertEquals("pt-BR", StoreMessages.language(Texts.tagOf("pt", "BR")));
        assertEquals("en-US", StoreMessages.language(Texts.tagOf("en", "GB")));
    }
}
