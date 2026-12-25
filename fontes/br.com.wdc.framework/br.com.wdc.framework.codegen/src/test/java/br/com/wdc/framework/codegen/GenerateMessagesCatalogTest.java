package br.com.wdc.framework.codegen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.Gson;

/** What reading a catalog refuses, and the placeholders it reads, plurals and selects included. */
public class GenerateMessagesCatalogTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private Path catalog(Map<String, Map<String, String>> languages) throws IOException {
        var dir = temp.newFolder()
                .toPath();
        for (var language : languages.entrySet()) {
            var folder = Files.createDirectories(dir.resolve(language.getKey()));
            Files.writeString(folder.resolve("texts.json"), new Gson().toJson(language.getValue()));
        }
        return dir;
    }

    private String refusal(Map<String, Map<String, String>> languages) throws IOException {
        var dir = catalog(languages);
        return assertThrows(IllegalStateException.class, () -> GenerateMessages.read(dir)).getMessage();
    }

    private static void assertMentions(String message, String... parts) {
        for (var part : parts) {
            assertTrue("'" + message + "' should mention " + part, message.contains(part));
        }
    }

    @Test
    public void aPluralWithoutOther_isRefused() throws IOException {
        assertMentions(refusal(Map.of("en-US", Map.of("pets", "{n, plural, one {# pet}}"))), "en-US", "pets", "other");
    }

    @Test
    public void aSelectWithoutOther_isRefused() throws IOException {
        assertMentions(refusal(Map.of("en-US", Map.of("owner", "{g, select, female {Her} male {His}}"))), "en-US",
                "owner", "other");
    }

    @Test
    public void branchesWhosePlaceholdersDifferAcrossLanguages_areRefused() throws IOException {
        assertMentions(refusal(Map.of(
                "en-US", Map.of("pets", "{n, plural, one {# pet of {owner}} other {# pets of {owner}}}"),
                "pt-BR", Map.of("pets", "{n, plural, one {# pet} other {# pets}}"))), "pt-BR", "pets");
    }

    @Test
    public void aPlaceholderOfAnotherTypeInABranch_isRefused() throws IOException {
        assertMentions(refusal(Map.of(
                "en-US", Map.of("pets", "{n, plural, one {# pet, {d,date}} other {# pets, {d,date}}}"),
                "pt-BR", Map.of("pets", "{n, plural, one {# pet, {d,number}} other {# pets, {d,number}}}"))),
                "pt-BR", "pets");
    }

    @Test
    public void anUnknownCategory_isRefused() throws IOException {
        assertMentions(refusal(Map.of("en-US", Map.of("pets", "{n, plural, single {# pet} other {# pets}}"))),
                "en-US", "pets", "single");
    }

    @Test
    public void aSelectorTwice_isRefused() throws IOException {
        assertMentions(refusal(Map.of("en-US", Map.of("pets", "{n, plural, one {a} one {b} other {c}}"))), "en-US",
                "pets", "one");
    }

    @Test
    public void anUnclosedBrace_isRefused() throws IOException {
        assertMentions(refusal(Map.of("en-US", Map.of("pets", "{n, plural, one {# pet} other {# pets}"))), "en-US",
                "pets");
    }

    @Test
    public void anUnknownType_isRefused() throws IOException {
        assertMentions(refusal(Map.of("en-US", Map.of("pets", "{n,count}"))), "en-US", "pets", "count");
    }

    @Test
    public void branchesOnAnotherType_areRefused() throws IOException {
        assertMentions(refusal(Map.of("en-US", Map.of("pets", "{n, number, one {a} other {b}}"))), "en-US", "pets");
    }

    @Test
    public void aLanguageWithoutPluralRules_isRefused() throws IOException {
        assertMentions(refusal(Map.of("en-US", Map.of("hi", "Hi"), "ja-JP", Map.of("hi", "Konnichiwa"))), "ja-JP");
    }

    @Test
    public void eachLanguageMayHaveBranchesOfItsOwn() throws IOException {
        var texts = GenerateMessages.read(catalog(Map.of(
                "en-US", Map.of("pets", "{n, plural, one {# pet} other {# pets}}"),
                "pt-BR", Map.of("pets", "{n, plural, =0 {Nenhum} one {# pet} many {# de pets} other {# pets}}"))));
        assertEquals(2, texts.size());
    }

    @Test
    public void thePlaceholdersOfAText_includeThoseInItsBranches() {
        assertEquals(Map.of("g", "select", "n", "plural", "name", "text"), GenerateMessages.placeholders(
                "{g, select, female {She has {n, plural, one {# pet} other {# pets}}} other {They have}}, {name}"));
    }
}
