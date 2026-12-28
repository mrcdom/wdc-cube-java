package br.com.wdc.framework.codegen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import javax.tools.ToolProvider;

import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.Gson;

/**
 * A catalog far past what one Java method holds, and a module catalog next to it: the generated Java compiles (as Java
 * 8), finds every key in every language, falls back as before, and finds a module's keys once its catalog is added.
 */
public class GenerateMessagesScaleTest {

    @ClassRule
    public static final TemporaryFolder TEMP = new TemporaryFolder();

    /** 6,000 keys in three languages: 18,000 texts, where one method stopped at about 5,000. */
    private static final int KEYS = 6_000;

    private static final int MODULE_KEYS = 4_000;

    private static final Gson GSON = new Gson();

    private static Path base;

    private static URLClassLoader loader;

    private static Method text;

    private static Method format;

    private static Method add;

    @BeforeClass
    public static void generateAndCompile() throws Exception {
        base = TEMP.newFolder("scale").toPath();
        var app = new LinkedHashMap<String, Map<String, String>>();
        app.put("en-US", texts("Text", KEYS));
        app.put("pt-BR", texts("Texto", KEYS));
        app.put("it-IT", texts("Testo", KEYS));
        formats(app);
        catalog(base.resolve("app"), app);
        var finance = new LinkedHashMap<String, Map<String, String>>();
        finance.put("en-US", module("Entry", MODULE_KEYS));
        finance.put("pt-BR", module("Lançamento", MODULE_KEYS));
        catalog(base.resolve("finance"), finance);

        var root = new GenerateMessages.Config(base)
                .withCatalog(Path.of("app"))
                .withCatalogLabel("app")
                .withTextsClass("AppTexts")
                .withFactoriesClass("AppMessages")
                .withJavaTexts(Path.of("java/app"), "app")
                .withJavaFactories(Path.of("java/app"), "app")
                .withModule("finance", Path.of("finance"))
                .withTypeScript(Path.of("ts/messages.ts"))
                .withDart(Path.of("dart/messages.dart"));
        GenerateMessages.render(root)
                .write();
        GenerateMessages.render(new GenerateMessages.Config(base)
                .withCatalog(Path.of("finance"))
                .withCatalogLabel("finance")
                .withTextsClass("FinanceTexts")
                .withFactoriesClass("FinanceMessages")
                .withModuleOf("app.AppTexts", "finance")
                .withMessageClass("app.Message")
                .withJavaTexts(Path.of("java/finance"), "finance")
                .withJavaFactories(Path.of("java/finance"), "finance"))
                .write();
        Files.writeString(base.resolve("java/app/Message.java"), MESSAGE, StandardCharsets.UTF_8);

        var classes = TEMP.newFolder("classes").toPath();
        var sources = new ArrayList<String>(List.of("--release", "8", "-Xlint:-options", "-d", classes.toString()));
        try (Stream<Path> files = Files.walk(base.resolve("java"))) {
            files.filter(p -> p.toString()
                    .endsWith(".java"))
                    .forEach(p -> sources.add(p.toString()));
        }
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertEquals("the generated Java compiles", 0, compiler.run(null, null, null, sources.toArray(String[]::new)));
        loader = new URLClassLoader(new java.net.URL[] { classes.toUri()
                .toURL() });
        var texts = loader.loadClass("app.AppTexts");
        text = texts.getMethod("text", String.class, String.class);
        format = texts.getMethod("format", String.class, String.class, Map.class);
        add = texts.getMethod("add", loader.loadClass("app.AppTexts$Catalog"));
    }

    @Test
    public void theLanguagesAreAnEnum_theDefaultFirst() throws Exception {
        var language = loader.loadClass("app.AppTexts$Language");
        var constants = language.getEnumConstants();
        var tag = language.getMethod("tag");
        var names = new ArrayList<String>();
        for (var constant : constants) {
            names.add(((Enum<?>) constant).name() + "=" + tag.invoke(constant));
        }
        assertEquals(List.of("EN_US=en-US", "IT_IT=it-IT", "PT_BR=pt-BR"), names);
        assertEquals(constants[0], language.getField("DEFAULT")
                .get(null));
        var of = language.getMethod("of", String.class);
        assertEquals(constants[2], of.invoke(null, "pt-BR"));
        assertEquals("of is exact", null, of.invoke(null, "pt"));
        assertEquals(null, of.invoke(null, "fr-FR"));
        var match = language.getMethod("match", String.class);
        assertEquals(constants[2], match.invoke(null, "pt"));
        assertEquals(constants[1], match.invoke(null, "it_IT"));
        assertEquals("the default for one it does not have", constants[0], match.invoke(null, "fr-FR"));
        assertEquals(constants[0], match.invoke(null, (Object) null));

        var ts = Files.readString(base.resolve("ts/messages.ts"));
        assertTrue(ts.contains("export const Language = {\n  EN_US: \"en-US\",\n  IT_IT: \"it-IT\",\n  PT_BR: \"pt-BR\",\n} as const"));
        assertTrue(ts.contains("export const DEFAULT_LANGUAGE: Language = Language.EN_US"));
        var dart = Files.readString(base.resolve("dart/messages.dart"));
        assertTrue(dart.contains("enum Language {\n  enUs('en-US'),\n  itIt('it-IT'),\n  ptBr('pt-BR');"));
    }

    @Test
    public void everyKeyIsFoundInEveryLanguage() throws Exception {
        for (int i = 1; i < KEYS; i += 7) {
            if (i % 10 == 0) {
                continue;
            }
            assertEquals("Text " + i, text.invoke(null, "en-US", key(i)));
            assertEquals("Texto " + i, text.invoke(null, "pt-BR", key(i)));
            assertEquals("Testo " + i, text.invoke(null, "it", key(i)));
        }
    }

    @Test
    public void anUnknownKeyIsItself_andAnUnknownLanguageTheDefault() throws Exception {
        assertEquals("area0.missing", text.invoke(null, "pt-BR", "area0.missing"));
        assertEquals("Text 42", text.invoke(null, "fr-FR", key(42)));
    }

    @Test
    public void placeholdersAreFormattedInTheLanguage() throws Exception {
        assertEquals("Texto 10 1.234,5", format.invoke(null, "pt-BR", key(10), Map.of("n", "1234.5")));
        assertEquals("Text 10 1,234.5", format.invoke(null, "en-US", key(10), Map.of("n", "1234.5")));
    }

    @Test
    public void aModulesKeysAreFoundOnceItsCatalogIsAdded() throws Exception {
        var catalog = loader.loadClass("finance.FinanceTexts")
                .getField("CATALOG")
                .get(null);
        // a test of its own would order the classes' state; this one adds it once and checks before and after
        assertEquals("before it is added, the key is itself", "finance.entry7", text.invoke(null, "pt-BR", "finance.entry7"));
        add.invoke(null, catalog);
        assertEquals("Lançamento 7", text.invoke(null, "pt-BR", "finance.entry7"));
        assertEquals("a language the module lacks shows the default's", "Entry 7",
                text.invoke(null, "it-IT", "finance.entry7"));
        assertEquals("Lançamento 3999 2", format.invoke(null, "pt-BR", "finance.entry3999", Map.of("n", "2")));
        var twice = assertThrows(InvocationTargetException.class, () -> add.invoke(null, catalog));
        assertTrue(twice.getCause()
                .getMessage(), twice.getCause()
                        .getMessage()
                        .contains("added already"));
    }

    @Test
    public void theFactoriesOfAModuleMakeTheApplicationsMessage() throws Exception {
        var factory = loader.loadClass("finance.FinanceMessages")
                .getMethod("financeEntry10", Number.class);
        var message = factory.invoke(null, 3);
        assertEquals("finance.entry10", message.getClass()
                .getField("key")
                .get(message));
    }

    @Test
    public void theClientsCarryTheModulesTexts_eachLanguageInAFileOfItsOwn() throws IOException {
        var ts = Files.readString(base.resolve("ts/messages.ts"));
        assertTrue("the default language is in the catalog's file", ts.contains("\"finance.entry7\": \"Entry 7\""));
        assertTrue("another language is loaded", ts.contains("import(\"./messages.pt-BR\")"));
        assertTrue(Files.readString(base.resolve("ts/messages.pt-BR.ts"))
                .contains("\"finance.entry7\": \"Lançamento 7\""));
        var dart = Files.readString(base.resolve("dart/messages.dart"));
        assertTrue(dart.contains("import 'messages_pt_br.dart' deferred as pt_br;"));
        assertTrue(Files.readString(base.resolve("dart/messages_it_it.dart"))
                .contains("'area0.key7': 'Testo 7'"));
    }

    @Test
    public void aCatalogPastTheLimitIsRefused_namingWhatToDo() throws IOException {
        var dir = base.resolve("huge");
        var huge = new LinkedHashMap<String, Map<String, String>>();
        huge.put("en-US", texts("Text", GenerateMessages.MAX_KEYS + 1));
        formats(huge);
        catalog(dir, huge);
        var failure = assertThrows(IllegalStateException.class, () -> GenerateMessages.render(new GenerateMessages.Config(base)
                .withCatalog(Path.of("huge"))
                .withCatalogLabel("huge")
                .withJavaTexts(Path.of("java/huge"), "huge")));
        assertTrue(failure.getMessage(), failure.getMessage()
                .contains("module catalogs"));
    }

    @Test
    public void aModulesKeyOutsideItsNamespaceIsRefused() throws IOException {
        var dir = base.resolve("stray");
        var stray = new LinkedHashMap<String, Map<String, String>>();
        stray.put("en-US", Map.of("finance.entry1", "One", "billing.entry2", "Two"));
        catalog(dir, stray);
        var failure = assertThrows(IllegalStateException.class, () -> GenerateMessages.render(new GenerateMessages.Config(base)
                .withCatalog(Path.of("stray"))
                .withCatalogLabel("stray")
                .withModuleOf("app.AppTexts", "finance")
                .withJavaTexts(Path.of("java/stray"), "stray")));
        assertTrue(failure.getMessage(), failure.getMessage()
                .contains("billing.entry2"));
    }

    private static String key(int i) {
        return "area" + i / 100 + ".key" + i;
    }

    /** Keys spread over 60 namespaces; one in ten has a number to format. */
    private static Map<String, String> texts(String word, int count) {
        var out = new LinkedHashMap<String, String>();
        for (int i = 0; i < count; i++) {
            out.put(key(i), word + " " + i + (i % 10 == 0 ? " {n,number}" : ""));
        }
        return out;
    }

    private static Map<String, String> module(String word, int count) {
        var out = new LinkedHashMap<String, String>();
        for (int i = 0; i < count; i++) {
            out.put("finance.entry" + i, word + " " + i + (i % 10 == 0 || i == count - 1 ? " {n,number}" : ""));
        }
        return out;
    }

    private static void formats(Map<String, Map<String, String>> catalog) {
        for (var language : catalog.keySet()) {
            var english = language.equals("en-US");
            var texts = catalog.get(language);
            texts.put("format.groupSeparator", english ? "," : ".");
            texts.put("format.decimalSeparator", english ? "." : ",");
            texts.put("format.date", english ? "MM/dd/yyyy" : "dd/MM/yyyy");
            texts.put("format.dateTime", english ? "MM/dd/yyyy h:mm a" : "dd/MM/yyyy HH:mm");
        }
    }

    private static void catalog(Path dir, Map<String, Map<String, String>> catalog) throws IOException {
        for (var language : catalog.entrySet()) {
            var folder = dir.resolve(language.getKey());
            Files.createDirectories(folder);
            Files.writeString(folder.resolve("texts.json"), GSON.toJson(language.getValue()), StandardCharsets.UTF_8);
        }
    }

    /** The application's message, as the factories make it. */
    private static final String MESSAGE = """
            package app;

            public final class Message {

                public final String key;

                public final Object[] args;

                private Message(String key, Object[] args) {
                    this.key = key;
                    this.args = args;
                }

                public static Message of(String key, Object... nameValue) {
                    return new Message(key, nameValue);
                }

                public static String number(Number value) {
                    return value == null ? null : value.toString();
                }

                public static String date(java.time.LocalDate value) {
                    return value == null ? null : value.toString();
                }

                public static String dateTime(java.time.Instant value) {
                    return value == null ? null : value.toString();
                }
            }
            """;
}
