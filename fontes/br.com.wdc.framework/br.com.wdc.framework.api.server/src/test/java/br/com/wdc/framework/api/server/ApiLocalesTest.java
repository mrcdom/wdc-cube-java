package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertEquals;

import java.time.ZoneId;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.commons.locale.ClientLocale;

/** How the server reads the language and the time zone a client tells. */
public class ApiLocalesTest {

    private static final ApiLocales STORE = ApiLocales.of("en-US", "pt-BR", "it-IT")
            .withTimeZone(ZoneId.of("UTC"));

    private static String languageOf(String acceptLanguage) {
        return STORE.resolve(new ClientLocale(acceptLanguage, null))
                .language();
    }

    @Test
    public void anAcceptLanguage_isReadByItsWeights_theOrderKeptWhenEqual() {
        assertEquals(List.of("it", "pt-BR", "en"), ApiLocales.parseAcceptLanguage("en;q=0.5, it, pt-BR;q=0.8"));
        assertEquals(List.of("pt-BR", "en-US"), ApiLocales.parseAcceptLanguage("pt-BR, en-US"));
    }

    @Test
    public void aRefusedOrWildOrMalformedEntry_isLeftOut() {
        assertEquals(List.of("fr"), ApiLocales.parseAcceptLanguage("de;q=0, *, fr, not a tag, es;q=bad"));
        assertEquals(List.of(), ApiLocales.parseAcceptLanguage(""));
        assertEquals(List.of(), ApiLocales.parseAcceptLanguage(null));
    }

    @Test
    public void theFirstLanguageTheServerSpeaks_isTaken() {
        assertEquals("it-IT", languageOf("fr-FR, it-IT;q=0.9, pt-BR;q=0.8"));
        assertEquals("by its case", "pt-BR", languageOf("PT-br"));
    }

    @Test
    public void aLanguageOnlyByItsBase_takesTheServersOfThatBase() {
        assertEquals("pt-BR", languageOf("pt-PT"));
        assertEquals("pt-BR", languageOf("pt"));
        assertEquals("it-IT", languageOf("it-CH"));
    }

    @Test
    public void noLanguageTheServerSpeaks_isTheDefault() {
        assertEquals("en-US", languageOf("ja-JP, ko"));
        assertEquals("en-US", languageOf(null));
        assertEquals("en-US", languageOf("*"));
    }

    @Test
    public void withNoLanguagesListed_theClientsFirstIsTaken() {
        assertEquals("de-AT", ApiLocales.DEFAULT.resolve(new ClientLocale("de-AT, en;q=0.5", null))
                .language());
        assertEquals("en-US", ApiLocales.DEFAULT.resolve(ClientLocale.UNKNOWN)
                .language());
    }

    @Test
    public void aTimeZone_isAnIanaZoneOrAnOffset_orTheServersDefault() {
        assertEquals("America/Sao_Paulo", STORE.resolve(new ClientLocale(null, "America/Sao_Paulo"))
                .timeZone());
        assertEquals("-03:00", STORE.resolve(new ClientLocale(null, "-03:00"))
                .timeZone());
        assertEquals("UTC", STORE.resolve(new ClientLocale(null, "Mars/Olympus"))
                .timeZone());
        assertEquals("UTC", STORE.resolve(ClientLocale.UNKNOWN)
                .timeZone());
    }

    @Test
    public void aValueTooLongOrBlank_isNone() {
        var told = new ClientLocale("  ", "x".repeat(ClientLocale.MAX_LENGTH + 1));
        assertEquals(ClientLocale.UNKNOWN, told);
    }
}
