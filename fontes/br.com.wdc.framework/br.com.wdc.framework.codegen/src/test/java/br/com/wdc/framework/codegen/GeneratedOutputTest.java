package br.com.wdc.framework.codegen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** The files a generator owns, the design tokens' modes, and the jOOQ classes of an H2 schema. */
public class GeneratedOutputTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private Path base;

    @Before
    public void base() {
        base = temp.getRoot()
                .toPath();
    }

    // :: GeneratedFiles

    private GeneratedFiles files(Map<Path, String> files) {
        return new GeneratedFiles("G", base, files, List.of(Path.of("out")));
    }

    @Test
    public void write_writesWhatChanged_andDeletesWhatNothingMakes() throws IOException {
        var a = Path.of("out/a.txt");
        var b = Path.of("out/sub/b.txt");
        assertEquals("2 files, 2 written, 0 deleted", files(Map.of(a, "A", b, "B")).write()
                .toString());
        assertEquals("2 files, 0 written, 0 deleted", files(Map.of(a, "A", b, "B")).write()
                .toString());
        assertEquals("1 files, 1 written, 1 deleted", files(Map.of(a, "A2")).write()
                .toString());
        assertEquals("A2", Files.readString(base.resolve(a)));
        assertFalse("an emptied folder goes", Files.exists(base.resolve("out/sub")));
    }

    @Test
    public void problems_nameWhatIsMissingStaleOrLeftOver() throws IOException {
        files(Map.of(Path.of("out/a.txt"), "A", Path.of("out/old.txt"), "O")).write();
        Files.writeString(base.resolve("out/a.txt"), "edited");
        var wanted = new LinkedHashMap<Path, String>();
        wanted.put(Path.of("out/a.txt"), "A");
        wanted.put(Path.of("out/new.txt"), "N");
        var made = files(wanted);
        assertEquals(List.of(
                Path.of("out/a.txt") + " is stale: run G",
                Path.of("out/new.txt") + " is missing: run G",
                Path.of("out/old.txt") + " is made by nothing any more: run G, which deletes it"), made.problems());
        assertThrows(AssertionError.class, made::assertFresh);
        made.write();
        made.assertFresh();
    }

    @Test
    public void aFileOutsideTheOwnedFolders_isNeverDeleted() throws IOException {
        Files.writeString(base.resolve("mine.txt"), "M");
        files(Map.of(Path.of("out/a.txt"), "A")).write();
        assertTrue(Files.exists(base.resolve("mine.txt")));
    }

    // :: design tokens

    private static final String TOKENS = """
            {
              "color": {
                "$type": "color",
                "surface": { "$value": "#ffffff" },
                "text": { "$value": "#1d1d1f" }
              },
              "space": {
                "$type": "dimension",
                "md": { "$value": "16px" }
              }
            }
            """;

    private GenerateDesignTokens.Config tokens(String dark) throws IOException {
        Files.writeString(base.resolve("tokens.json"), TOKENS);
        Files.writeString(base.resolve("tokens.dark.json"), dark);
        return new GenerateDesignTokens.Config(base)
                .withSource(Path.of("tokens.json"))
                .withPrefix("app")
                .withCss(Path.of("out/tokens.css"))
                .withMode("dark", "[data-theme=\"dark\"]");
    }

    @Test
    public void aMode_writesOnlyTheTokensItChanges_underItsSelector() throws IOException {
        var css = GenerateDesignTokens.render(tokens("""
                { "color": { "$type": "color", "surface": { "$value": "#121212" } } }
                """))
                .content("out/tokens.css");
        assertTrue(css, css.contains(":root {\n  --app-color-surface: #ffffff;\n  --app-color-text: #1d1d1f;\n"));
        assertTrue(css, css.contains("[data-theme=\"dark\"] {\n  --app-color-surface: #121212;\n}"));
        assertFalse(css, css.contains("--app-color-text: #1d1d1f;\n}"));
    }

    @Test
    public void aModeToken_theBaseLacks_isRefused() throws IOException {
        var config = tokens("""
                { "color": { "$type": "color", "glow": { "$value": "#ff0000" } } }
                """);
        var message = assertThrows(IllegalStateException.class, () -> GenerateDesignTokens.render(config))
                .getMessage();
        assertTrue(message, message.contains("dark") && message.contains("glow"));
    }

    @Test
    public void aModeToken_ofAnotherType_isRefused() throws IOException {
        var config = tokens("""
                { "space": { "$type": "color", "md": { "$value": "#ff0000" } } }
                """);
        var message = assertThrows(IllegalStateException.class, () -> GenerateDesignTokens.render(config))
                .getMessage();
        assertTrue(message, message.contains("dark") && message.contains("space-md"));
    }

    // :: jOOQ

    @Test
    public void theJooqClasses_comeFromTheSchemaThePreparationMakes() throws Exception {
        GenerateJooqSchema.run(new GenerateJooqSchema.Config(base)
                .withJdbc("jdbc:h2:mem:codegen_test;DB_CLOSE_DELAY=-1", "sa", "")
                .withExcludes("EN_SKIPPED")
                .withPrepare(connection -> {
                    try (Statement statement = connection.createStatement()) {
                        statement.execute("CREATE TABLE EN_PET (ID BIGINT PRIMARY KEY, NAME VARCHAR(80))");
                        statement.execute("CREATE TABLE EN_SKIPPED (ID BIGINT)");
                    }
                })
                .withTarget(Path.of("gen"), "app.scheme"));
        var pet = base.resolve("gen/app/scheme/tables/EnPet.java");
        assertTrue("the table's class is written", Files.exists(pet));
        assertTrue(Files.readString(pet)
                .startsWith("// @formatter:off"));
        assertFalse("what is excluded is not", Files.exists(base.resolve("gen/app/scheme/tables/EnSkipped.java")));
    }
}
