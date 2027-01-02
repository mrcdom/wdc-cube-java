package br.com.wdc.framework.codegen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.file.Path;

import org.junit.Test;

/** The contract carries the javadoc of each scope's props and events, in each client's language. */
public class ViewContractDocTest {

    private static final GeneratedFiles FILES = GenerateViewContract.render(new GenerateViewContract.Config(Path.of(""))
            .withPresentation("br.com.wdc.framework.codegen.documented")
            .withClassLoader(ViewContractDocTest.class.getClassLoader())
            .withDialogMessage(String.class)
            .withSources(Path.of("src/test/java"))
            .withTypeScript(Path.of("ts"))
            .withDart(Path.of("dart"))
            .withJava("client", Path.of("java")));

    @Test
    public void aPropsJavadoc_goesBesideIt_andOneWithNoneHasNone() {
        assertEquals("""
                export type LibraryState = {
                  /** The library's title (its name; what the address calls it), in the user's language. */
                  title?: string
                  note?: string
                  /** The shelves, in order. */
                  shelvesViewIds?: string[]
                  /** How many books each subject has. */
                  books?: Record<string, number>
                  subjects?: string[]
                  /** The entry open: a<id> for a visit, {v<id>} for a loan; none by Entry.code. */
                  open?: string
                  /** The colour, #rrggbb; remotely {"c": {"rgb": {...}}}, once. */
                  color?: string
                  entry?: Entry
                }
                """, stateOf("LibraryState"));
    }

    @Test
    public void aNestedScopesProps_haveTheirOwn_notThoseOfTheSameNameOutside() {
        assertEquals("""
                export type ShelfState = {
                  /** The shelf's title. */
                  title?: string
                  /** The shelf's own note. */
                  note?: string
                }
                """, stateOf("ShelfState"));
    }

    @Test
    public void anEventsJavadoc_goesOnItsSender_andAClassesOnItsState() {
        var unit = FILES.content("ts/LibraryScope.ts");
        assertTrue(unit, unit.contains("  /** Opens the library. */\n  readonly onOpen = "));
        assertTrue(unit, unit.contains(
                "/** A library's screen; unlike the class ShelfScope, it has braces { in its texts. */\nexport type LibraryState"));
        assertTrue(unit, unit.contains("/** A shelf of the library. */\nexport type ShelfState"));
    }

    @Test
    public void aRecordsComponents_haveTheirParam_whole() {
        var unit = FILES.content("ts/Entry.ts");
        assertTrue(unit, unit.contains("  /** its code, b<n>, as LibraryScope.open names it */\n  code?: string\n"));
        assertTrue(unit, unit.contains("  /** its title */\n  title?: string\n"));
    }

    @Test
    public void whereACommentIsMarkup_anAngleBracketIsWrittenForIt() {
        var escaped = "a&lt;id> for a visit, {v&lt;id>} for a loan";
        for (var suffix : new String[] { ".dart", ".java" }) {
            assertTrue(suffix, FILES.files()
                    .entrySet()
                    .stream()
                    .anyMatch(file -> file.getKey()
                            .toString()
                            .endsWith(suffix)
                            && file.getValue()
                                    .contains(escaped)));
        }
    }

    @Test
    public void theOtherLanguages_haveThemToo() {
        for (var suffix : new String[] { ".dart", ".java" }) {
            assertTrue(suffix, FILES.files()
                    .entrySet()
                    .stream()
                    .anyMatch(file -> file.getKey()
                            .toString()
                            .endsWith(suffix)
                            && file.getValue()
                                    .contains("How many books each subject has.")));
        }
    }

    private static String stateOf(String name) {
        var unit = FILES.content("ts/LibraryScope.ts");
        int from = unit.indexOf("export type " + name + " = {");
        return unit.substring(from, unit.indexOf("\n}\n", from) + 3);
    }
}
