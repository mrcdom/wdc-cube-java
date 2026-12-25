package br.com.wdc.store.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.TimeZone;

import com.google.gson.stream.JsonWriter;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.wdc.framework.commons.gson.JsonExtensibleObjectOutput;
import br.com.wdc.framework.cube.remote.ScopeSerializer;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.scripts.codegen.GenerateMessages;

/**
 * The UI text catalog: every language has every key with the same placeholders and types ({@link GenerateMessages#read}
 * checks it), the generated code of every technology matches the catalog, and a message is shown in the user's
 * language, its arguments formatted by their types.
 */
public class MessagesCatalogTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    /** {@code fontes/}, from this module's folder. */
    static final Path FONTES = Path.of("../..").toAbsolutePath().normalize();

    @Test
    public void theGeneratedCodeMatchesTheCatalog() throws IOException {
        for (var file : GenerateMessages.render(FONTES).entrySet()) {
            var onDisk = Files.readString(FONTES.resolve(file.getKey()), StandardCharsets.UTF_8);
            assertEquals(file.getKey() + " is stale: run GenerateMessages", file.getValue(), onDisk);
        }
    }

    @Test
    public void everyLanguageHasEveryKey() {
        var catalog = GenerateMessages.read(FONTES.resolve(GenerateMessages.CATALOG));
        var keys = catalog.get("en-US").keySet();
        assertTrue(keys.size() > 50);
        assertEquals(keys, catalog.get("pt-BR").keySet());
    }

    @Test
    public void aMessageIsShownInTheUsersLanguage() {
        Message message = Messages.errorSigninTooManySeconds(30);
        assertEquals("error.signin.tooManySeconds", message.key());
        assertEquals("30", message.args().get("seconds"));
        assertEquals("Too many failed sign-ins. Try again in 30 s.", message.in("en-US"));
        assertEquals("Muitas tentativas de entrada sem sucesso. Tente de novo em 30 s.", message.in("pt-BR"));
        assertEquals("a language from its family", message.in("pt-BR"), message.in("pt-PT"));
        assertEquals("the default for any other", message.in("en-US"), message.in("fr-FR"));
    }

    @Test
    public void languagesAreChosenFromTags() {
        assertEquals("pt-BR", StoreMessages.language("pt"));
        assertEquals("pt-BR", StoreMessages.language("pt_BR"));
        assertEquals("en-US", StoreMessages.language("en-GB"));
        assertEquals("en-US", StoreMessages.language(null));
        assertEquals("dd/MM/yyyy", StoreMessages.text("pt-BR", StoreMessages.FORMAT_DATE));
        assertEquals("a key the catalog lacks shows as itself", "no.such.key", StoreMessages.text("en-US", "no.such.key"));
    }

    @Test
    public void aNumberIsGroupedWithTheSeparatorsOfTheLanguage() {
        assertEquals("1,234,567.25", StoreMessages.numberText("en-US", "1234567.25"));
        assertEquals("1.234.567,25", StoreMessages.numberText("pt-BR", "1234567.25"));
        assertEquals("-3", StoreMessages.numberText("en-US", "-3"));
        assertEquals("999", StoreMessages.numberText("pt-BR", "999"));

        var message = Messages.errorCartQuantityAboveMaximum(9_999);
        assertEquals("9999", message.args()
                .get("max"));
        assertTrue(message.in("en-US"), message.in("en-US")
                .contains("at most 9,999 of"));
        assertTrue(message.in("pt-BR"), message.in("pt-BR")
                .contains("máximo 9.999 de"));
    }

    @Test
    public void aNumberTravelsAsAPlainDecimal() {
        assertEquals("1234.5", Message.number(1234.5));
        assertEquals("3", Message.number(3.0));
        assertEquals("10000000000", Message.number(1e10));
        assertEquals("0.1", Message.number(0.1f));
        assertEquals("-12", Message.number(-12L));
        assertEquals("0.000001", Message.number(new BigDecimal("1E-6")));
        assertEquals("NaN", Message.number(Double.NaN));
        assertEquals("Too many failed sign-ins. Try again in 1,234.5 s.", Messages.errorSigninTooManySeconds(1234.5)
                .in("en-US"));
    }

    @Test
    public void aDateAndADateTimeFollowThePatternsOfTheLanguage() {
        var zone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"));
        try {
            assertEquals("2026-12-18", Message.date(LocalDate.of(2026, 12, 18)));
            assertEquals("2026-12-18T13:40:00Z", Message.dateTime(Instant.parse("2026-12-18T13:40:00Z")));

            assertEquals("12/18/2026", StoreMessages.dateText("en-US", "2026-12-18"));
            assertEquals("18/12/2026", StoreMessages.dateText("pt-BR", "2026-12-18"));
            assertEquals("02/29/2024", StoreMessages.dateText("en-US", "2024-02-29"));

            // in the default time zone, UTC-3
            assertEquals("12/18/2026 10:40 AM", StoreMessages.dateTimeText("en-US", "2026-12-18T13:40:00Z"));
            assertEquals("18/12/2026 10:40", StoreMessages.dateTimeText("pt-BR", "2026-12-18T13:40:00Z"));
            assertEquals("12/19/2026 12:05 AM", StoreMessages.dateTimeText("en-US", "2026-12-19T03:05:59.999Z"));
            assertEquals("18/12/2026 23:40", StoreMessages.dateTimeText("pt-BR", "2026-12-18T23:40-03:00"));
            assertEquals("01/01/1970 9:00 PM", StoreMessages.dateTimeText("en-US", "1970-01-02T00:00:00Z"));
        } finally {
            TimeZone.setDefault(zone);
        }
    }

    @Test
    public void aNestedMessageIsShownInTheSameLanguage() {
        var message = Messages.errorUnexpectedWithCause(Messages.errorSigninTooManySeconds(1500));
        assertEquals("An unexpected error occurred: Too many failed sign-ins. Try again in 1,500 s.", message.in("en-US"));
        assertEquals("Ocorreu um erro inesperado: Muitas tentativas de entrada sem sucesso. Tente de novo em 1.500 s.",
                message.in("pt-BR"));

        // as it travels, and back
        var wire = Map.of("key", "error.unexpectedWithCause", "args",
                Map.of("cause", Map.of("key", "error.signin.tooManySeconds", "args", Map.of("seconds", "1500"))));
        assertEquals(message, Message.fromWire(wire));
        assertEquals(message.in("pt-BR"), StoreMessages.message("pt-BR", wire));
        assertEquals("", StoreMessages.message("pt-BR", Map.of("args", Map.of())));
    }

    /** What the remote host writes of a scope: a field of it, the way {@code errorMessage} goes. */
    public static final class MessageHolder {

        public Message errorMessage;
    }

    @Test
    public void aNestedMessageTravelsAsANestedKeyAndArgs() {
        var holder = new MessageHolder();
        holder.errorMessage = Messages.errorUnexpectedWithCause(Messages.errorSigninTooManySeconds(1500));
        var out = new StringWriter();
        var json = new JsonExtensibleObjectOutput(new JsonWriter(out));
        new ScopeSerializer(json, (field, scope) -> null).write(holder, "v1");
        json.flush();

        assertEquals("{\"#\":\"v1\",\"errorMessage\":{\"key\":\"error.unexpectedWithCause\",\"args\":{\"cause\":"
                + "{\"key\":\"error.signin.tooManySeconds\",\"args\":{\"seconds\":\"1500\"}}}}}", out.toString());
    }

    @Test
    public void aValueThatDoesNotReadAsItsTypeShowsAsItIs() {
        assertEquals("12a", StoreMessages.numberText("en-US", "12a"));
        assertEquals("1e3", StoreMessages.numberText("en-US", "1e3"));
        assertEquals("1.", StoreMessages.numberText("en-US", "1."));
        assertEquals("", StoreMessages.numberText("en-US", ""));
        assertEquals("2026-02-30", StoreMessages.dateText("en-US", "2026-02-30"));
        assertEquals("18/12/2026", StoreMessages.dateText("en-US", "18/12/2026"));
        assertEquals("2026-12-18 13:40", StoreMessages.dateTimeText("en-US", "2026-12-18 13:40"));
        assertEquals("2026-12-18T25:00:00Z", StoreMessages.dateTimeText("en-US", "2026-12-18T25:00:00Z"));
        assertEquals("2026-12-18T13:40:00", StoreMessages.dateTimeText("en-US", "2026-12-18T13:40:00"));
        assertEquals("Too many failed sign-ins. Try again in soon s.",
                new Message(StoreMessages.ERROR_SIGNIN_TOO_MANY_SECONDS, Map.of("seconds", "soon")).in("en-US"));
    }

    @Test
    public void theGeneratorRefusesPlaceholdersOfAnotherTypeInAnotherLanguage() throws IOException {
        var catalog = catalog("{when,date}", "{when,datetime}");
        var failure = assertThrows(IllegalStateException.class, () -> GenerateMessages.read(catalog));
        assertTrue(failure.getMessage(), failure.getMessage()
                .contains("a.when"));

        assertThrows(IllegalStateException.class, () -> GenerateMessages.read(catalog("{when,date}", "{when}")));
        assertThrows(IllegalStateException.class, () -> GenerateMessages.read(catalog("{when,time}", "{when,time}")));
        // a text declares no type: {when,text} is refused as any other type not known
        assertThrows(IllegalStateException.class, () -> GenerateMessages.placeholders("At {when,text}."));
        assertEquals(Map.of("when", "text"), GenerateMessages.placeholders("At {when}."));
        assertEquals(Map.of("when", "date"), GenerateMessages.placeholders("On {when,date}."));
        assertEquals("On {when,date}.", GenerateMessages.read(catalog("On {when,date}.", "Em {when,date}."))
                .get("en-US")
                .get("a.when"));
    }

    @Test
    public void theGeneratorRefusesTwoKeysThatGiveTheSameAccessor() throws IOException {
        var dir = folder.newFolder()
                .toPath();
        for (var language : new String[] { "en-US", "pt-BR" }) {
            Files.createDirectories(dir.resolve(language));
            Files.writeString(dir.resolve(language)
                    .resolve("common.json"), "{\"cart.title\": \"Cart\", \"cartTitle\": \"Cart\"}");
        }
        var failure = assertThrows(IllegalStateException.class, () -> GenerateMessages.read(dir));
        assertTrue(failure.getMessage(), failure.getMessage()
                .contains("CART_TITLE"));
    }

    @Test
    public void theLanguages_areTheCatalogsFolders_theDefaultFirst() throws IOException {
        var dir = folder.newFolder()
                .toPath();
        for (var language : new String[] { "pt-BR", "es-ES", "en-US" }) {
            Files.createDirectories(dir.resolve(language));
            Files.writeString(dir.resolve(language)
                    .resolve("common.json"), "{\"a.title\": \"" + language + "\"}");
        }
        assertEquals(java.util.List.of("en-US", "es-ES", "pt-BR"), new java.util.ArrayList<>(GenerateMessages.read(dir)
                .keySet()));

        var noDefault = folder.newFolder()
                .toPath();
        Files.createDirectories(noDefault.resolve("pt-BR"));
        Files.writeString(noDefault.resolve("pt-BR")
                .resolve("common.json"), "{\"a.title\": \"x\"}");
        var failure = assertThrows(IllegalStateException.class, () -> GenerateMessages.read(noDefault));
        assertTrue(failure.getMessage(), failure.getMessage()
                .contains("en-US"));
    }

    /** A catalog of one key, {@code a.when}, with the text of each language. */
    private Path catalog(String english, String portuguese) throws IOException {
        var dir = folder.newFolder()
                .toPath();
        for (var language : Map.of("en-US", english, "pt-BR", portuguese)
                .entrySet()) {
            Files.createDirectories(dir.resolve(language.getKey()));
            Files.writeString(dir.resolve(language.getKey())
                    .resolve("common.json"), "{\"a.when\": \"" + language.getValue() + "\"}");
        }
        return dir;
    }
}
