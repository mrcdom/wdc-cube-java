package br.com.wdc.framework.codegen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import javax.tools.ToolProvider;

import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

/**
 * Plural and select as each runtime the texts generator writes shows them — Java, TypeScript (run by Node) and Dart —
 * in en-US, pt-BR and it-IT, from one catalog and one table of cases.
 */
public class PluralSelectRuntimesTest {

    @ClassRule
    public static final TemporaryFolder TEMP = new TemporaryFolder();

    private static final Gson GSON = new Gson();

    /** A case: the language, the key, the arguments as they travel, and the text it shows. */
    record Case(String language, String key, Map<String, String> args, String expected) {
    }

    private static final List<Case> CASES = new ArrayList<>();

    private static void expect(String language, String key, String expected, String... nameValue) {
        var args = new LinkedHashMap<String, String>();
        for (int i = 0; i < nameValue.length; i += 2) {
            args.put(nameValue[i], nameValue[i + 1]);
        }
        CASES.add(new Case(language, key, args, expected));
    }

    static {
        // an exact match comes before the category
        expect("en-US", "pets.count", "No pets", "n", "0");
        expect("pt-BR", "pets.count", "Nenhum pet", "n", "0");
        expect("it-IT", "pets.count", "Nessun animale", "n", "0");
        expect("en-US", "pets.exactOne", "Just one", "n", "1");
        expect("en-US", "pets.exactOne", "2 of them", "n", "2");

        // one: in en-US and it-IT only 1; in pt-BR 0 and 1, fractions of 1 included
        expect("en-US", "pets.count", "1 pet", "n", "1");
        expect("pt-BR", "pets.count", "1 pet", "n", "1");
        expect("it-IT", "pets.count", "1 animale", "n", "1");
        expect("en-US", "pets.plain", "0 pets", "n", "0");
        expect("pt-BR", "pets.plain", "0 pet", "n", "0");
        expect("it-IT", "pets.plain", "0 animali", "n", "0");
        expect("en-US", "pets.count", "1.5 pets", "n", "1.5");
        expect("pt-BR", "pets.count", "1,5 pet", "n", "1.5");
        expect("it-IT", "pets.count", "1,5 animali", "n", "1.5");

        // other, and # formatted like {n,number} in the language
        expect("en-US", "pets.count", "2 pets", "n", "2");
        expect("pt-BR", "pets.count", "1.234 pets", "n", "1234");
        expect("it-IT", "pets.count", "2 animali", "n", "2");

        // many: the millions, in pt-BR and it-IT; en-US has no such category
        expect("en-US", "pets.count", "1,000,000 pets", "n", "1000000");
        expect("pt-BR", "pets.count", "1.000.000 de pets", "n", "1000000");
        expect("it-IT", "pets.count", "1.000.000 di animali", "n", "1000000");

        // select: the branch the value names, else other
        expect("en-US", "pets.owner", "Her pets", "g", "female");
        expect("en-US", "pets.owner", "His pets", "g", "male");
        expect("en-US", "pets.owner", "Their pets", "g", "unknown");
        expect("pt-BR", "pets.owner", "Os pets dela", "g", "female");
        expect("it-IT", "pets.owner", "I loro animali", "g", "x");

        // nesting: a plural inside a select, with a placeholder of its own
        expect("en-US", "pets.summary", "She has 1 pet, Rex", "g", "female", "n", "1", "name", "Rex");
        expect("en-US", "pets.summary", "They have 3 pets, Rex", "g", "x", "n", "3", "name", "Rex");
        expect("pt-BR", "pets.summary", "Ela tem 0 pet, Rex", "g", "female", "n", "0", "name", "Rex");
        expect("it-IT", "pets.summary", "Hanno 1.000.000 di animali, Rex", "g", "x", "n", "1000000", "name",
                "Rex");
    }

    private static final Map<String, Map<String, String>> CATALOG = Map.of(
            "en-US", Map.of(
                    "pets.count", "{n, plural, =0 {No pets} one {# pet} other {# pets}}",
                    "pets.exactOne", "{n, plural, =1 {Just one} other {# of them}}",
                    "pets.plain", "{n, plural, one {# pet} other {# pets}}",
                    "pets.owner", "{g, select, female {Her pets} male {His pets} other {Their pets}}",
                    "pets.summary", "{g, select, female {She has {n, plural, one {# pet} other {# pets}}} "
                            + "other {They have {n, plural, one {# pet} other {# pets}}}}, {name}"),
            "pt-BR", Map.of(
                    "pets.count", "{n, plural, =0 {Nenhum pet} one {# pet} many {# de pets} other {# pets}}",
                    "pets.exactOne", "{n, plural, =1 {Só um} other {# deles}}",
                    "pets.plain", "{n, plural, one {# pet} other {# pets}}",
                    "pets.owner", "{g, select, female {Os pets dela} male {Os pets dele} other {Os pets deles}}",
                    "pets.summary", "{g, select, female {Ela tem {n, plural, one {# pet} other {# pets}}} "
                            + "other {Eles têm {n, plural, one {# pet} other {# pets}}}}, {name}"),
            "it-IT", Map.of(
                    "pets.count",
                    "{n, plural, =0 {Nessun animale} one {# animale} many {# di animali} other {# animali}}",
                    "pets.exactOne", "{n, plural, =1 {Solo uno} other {# di loro}}",
                    "pets.plain", "{n, plural, one {# animale} other {# animali}}",
                    "pets.owner", "{g, select, female {I suoi animali} male {I suoi animali} other {I loro animali}}",
                    "pets.summary", "{g, select, female {Ha {n, plural, one {# animale} many {# di animali} "
                            + "other {# animali}}} other {Hanno {n, plural, one {# animale} many {# di animali} "
                            + "other {# animali}}}}, {name}"));

    private static final Map<String, Map<String, String>> FORMAT = Map.of(
            "en-US", Map.of("format.groupSeparator", ",", "format.decimalSeparator", ".", "format.date", "MM/dd/yyyy",
                    "format.dateTime", "MM/dd/yyyy h:mm a"),
            "pt-BR", Map.of("format.groupSeparator", ".", "format.decimalSeparator", ",", "format.date", "dd/MM/yyyy",
                    "format.dateTime", "dd/MM/yyyy HH:mm"),
            "it-IT", Map.of("format.groupSeparator", ".", "format.decimalSeparator", ",", "format.date", "dd/MM/yyyy",
                    "format.dateTime", "dd/MM/yyyy HH:mm"));

    private static Path base;

    @BeforeClass
    public static void generate() throws IOException {
        base = TEMP.getRoot()
                .toPath();
        for (var language : CATALOG.keySet()) {
            var dir = Files.createDirectories(base.resolve("catalog")
                    .resolve(language));
            Files.writeString(dir.resolve("pets.json"), GSON.toJson(CATALOG.get(language)));
            Files.writeString(dir.resolve("format.json"), GSON.toJson(FORMAT.get(language)));
        }
        GenerateMessages.render(new GenerateMessages.Config(base)
                .withCatalog(Path.of("catalog"))
                .withName("the test")
                .withTextsClass("Texts")
                .withJavaTexts(Path.of("java/t"), "t")
                .withTypeScript(Path.of("ts/messages.ts"))
                .withDart(Path.of("dart/messages.dart"))
                .withDartFormatImport("format_utils.dart"))
                .write();
        Files.writeString(base.resolve("cases.json"), GSON.toJson(CASES));
    }

    @Test
    public void java_showsEachCase() throws Exception {
        var compiler = ToolProvider.getSystemJavaCompiler();
        var classes = Files.createDirectories(base.resolve("classes"));
        var source = base.resolve("java/t/Texts.java");
        assertEquals("the generated Java compiles", 0, compiler.run(null, null, null, "--release", "8", "-Xlint:-options", "-d",
                classes.toString(), source.toString()));
        try (var loader = new URLClassLoader(new java.net.URL[] { classes.toUri()
                .toURL() }, null)) {
            Method format = loader.loadClass("t.Texts")
                    .getMethod("format", String.class, String.class, Map.class);
            var shown = new ArrayList<String>();
            for (var c : CASES) {
                shown.add((String) format.invoke(null, c.language(), c.key(), c.args()));
            }
            assertShown(shown);
        }
    }

    @Test
    public void typeScript_showsEachCase() throws Exception {
        var node = tool("node", "/opt/homebrew/bin/node");
        assumeTrue("node is not installed", node != null);
        Files.writeString(base.resolve("ts/run.ts"), """
                import { readFileSync } from "node:fs"
                import { addTexts, text } from "./messages.ts"
                import ptBR from "./messages.pt-BR.ts"
                import itIT from "./messages.it-IT.ts"
                // what a client loads before it draws
                addTexts("pt-BR", ptBR)
                addTexts("it-IT", itIT)
                const cases = JSON.parse(readFileSync(process.argv[2], "utf8"))
                console.log(JSON.stringify(cases.map((c: any) => text(c.language, c.key, c.args))))
                """);
        assertShown(run(node, "--disable-warning=MODULE_TYPELESS_PACKAGE_JSON", base.resolve("ts/run.ts")
                .toString(), base.resolve("cases.json")
                        .toString()));
    }

    @Test
    public void dart_showsEachCase() throws Exception {
        var dart = tool("dart", "/opt/homebrew/share/flutter/bin/dart");
        assumeTrue("dart is not installed", dart != null);
        Files.writeString(base.resolve("dart/format_utils.dart"), """
                String formatDatePattern(DateTime date, String pattern) => pattern;
                """);
        Files.writeString(base.resolve("dart/run.dart"), """
                import 'dart:convert';
                import 'dart:io';
                import 'messages.dart';

                Future<void> main(List<String> args) async {
                  // what a client loads before it draws
                  await loadLanguage('pt-BR');
                  await loadLanguage('it-IT');
                  final cases = jsonDecode(File(args[0]).readAsStringSync()) as List;
                  print(jsonEncode([
                    for (final c in cases)
                      text(c['language'] as String, c['key'] as String, Map<String, Object?>.from(c['args'] as Map))
                  ]));
                }
                """);
        assertShown(run(dart, "run", base.resolve("dart/run.dart")
                .toString(), base.resolve("cases.json")
                        .toString()));
    }

    private static void assertShown(List<String> shown) {
        var expected = new ArrayList<String>();
        var got = new ArrayList<String>();
        for (int i = 0; i < CASES.size(); i++) {
            var c = CASES.get(i);
            expected.add(c.language() + " " + c.key() + " " + c.args() + " → " + c.expected());
            got.add(c.language() + " " + c.key() + " " + c.args() + " → " + shown.get(i));
        }
        assertEquals(String.join("\n", expected), String.join("\n", got));
    }

    private static List<String> run(String... command) throws Exception {
        var process = new ProcessBuilder(command).redirectErrorStream(false)
                .start();
        var out = new String(process.getInputStream()
                .readAllBytes(), StandardCharsets.UTF_8);
        var err = new String(process.getErrorStream()
                .readAllBytes(), StandardCharsets.UTF_8);
        if (!process.waitFor(120, TimeUnit.SECONDS) || process.exitValue() != 0) {
            throw new AssertionError(String.join(" ", command) + " failed:\n" + err + out);
        }
        var lines = out.strip()
                .split("\n");
        return GSON.fromJson(lines[lines.length - 1], new TypeToken<List<String>>() {
        }.getType());
    }

    /** The tool on the PATH, else at {@code fallback}; null when neither is there. */
    private static String tool(String name, String fallback) {
        for (var dir : System.getenv()
                .getOrDefault("PATH", "")
                .split(File.pathSeparator)) {
            var file = Path.of(dir, name);
            if (Files.isExecutable(file)) {
                return file.toString();
            }
        }
        return Files.isExecutable(Path.of(fallback)) ? fallback : null;
    }
}
