package br.com.wdc.framework.codegen;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** What the generator of the design tokens refuses. */
public class GenerateDesignTokensTest {

    private static final String TWICE = """
            { "color": { "$type": "color",
                "brand": { "900": { "$value": "#111111" } },
                "brand-900": { "$value": "#222222" } } }
            """;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private GenerateDesignTokens.Config css() {
        return new GenerateDesignTokens.Config(folder.getRoot()
                .toPath())
                .withSource(Path.of("tokens.json"))
                .withCss(Path.of("tokens.css"));
    }

    private void write(String file, String json) throws IOException {
        Files.writeString(folder.getRoot()
                .toPath()
                .resolve(file), json);
    }

    private static void assertNamesBoth(IllegalStateException refused) {
        var message = refused.getMessage();
        assertTrue(message, message.contains("color.brand.900") && message.contains("color.brand-900"));
    }

    /** One CSS variable for both: the last would win, and nothing would say so. */
    @Test
    public void twoTokensWithOneName_areRefused_namingBoth() throws IOException {
        write("tokens.json", TWICE);
        var config = css();

        assertNamesBoth(assertThrows(IllegalStateException.class, () -> GenerateDesignTokens.render(config)));
    }

    @Test
    public void twoTokensWithOneName_areRefusedInAModeToo() throws IOException {
        write("tokens.json", """
                { "color": { "$type": "color", "brand": { "900": { "$value": "#111111" } } } }
                """);
        write("tokens.dark.json", TWICE);
        var config = css().withMode("dark", "[data-theme=\"dark\"]");

        assertNamesBoth(assertThrows(IllegalStateException.class, () -> GenerateDesignTokens.render(config)));
    }
}
