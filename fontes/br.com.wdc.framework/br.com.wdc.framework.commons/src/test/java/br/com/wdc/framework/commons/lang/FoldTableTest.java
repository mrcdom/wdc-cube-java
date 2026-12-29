package br.com.wdc.framework.commons.lang;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.regex.Pattern;

import org.junit.Test;

/**
 * The table {@link Words#TABLE} takes the marks off with is the JVM's {@code java.text.Normalizer}, for every code
 * point. {@code FoldTable.java} is written by this test: run it with {@code -Dwdc.fold.write=true} to write it again
 * (a newer Java, a newer Unicode), then commit it.
 */
public class FoldTableTest {

    private static final Path SOURCE = Path.of("src/main/java/br/com/wdc/framework/commons/lang/FoldTable.java");

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    private static final int S_BASE = 0xAC00;
    private static final int S_COUNT = 11172;

    /** The code point's decomposition, its marks removed, by the JVM's Normalizer. */
    static String unmarked(int codePoint) {
        return MARKS.matcher(Normalizer.normalize(new String(Character.toChars(codePoint)), Normalizer.Form.NFD))
                .replaceAll("");
    }

    private static boolean isCodePoint(int cp) {
        return cp > 0xFFFF || !Character.isSurrogate((char) cp);
    }

    @Test
    public void theTable_isTheNormalizer_forEveryCodePoint() {
        var differ = 0;
        var first = -1;
        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
            if (!isCodePoint(cp)) {
                continue;
            }
            var text = new String(Character.toChars(cp));
            if (!unmarked(cp).equals(FoldTable.unmark(text))) {
                differ++;
                if (first < 0) {
                    first = cp;
                }
            }
        }
        if (differ > 0) {
            fail(differ + " code points differ from the Normalizer, the first U+" + Integer.toHexString(first)
                    .toUpperCase() + ": run this test with -Dwdc.fold.write=true and commit FoldTable.java");
        }
    }

    @Test
    public void aText_unmarksAsItsCodePoints() {
        var text = "Farmácia São José, Straße, 한국어, é̂, 𝐀";
        assertEquals(MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD))
                .replaceAll(""), FoldTable.unmark(text));
    }

    @Test
    public void theSource_isTheOneThisTestWrites() throws IOException {
        var expected = render();
        if (Boolean.getBoolean("wdc.fold.write")) {
            Files.writeString(SOURCE, expected, StandardCharsets.UTF_8);
            return;
        }
        assertEquals("FoldTable.java is stale: run this test with -Dwdc.fold.write=true and commit it", expected,
                Files.readString(SOURCE, StandardCharsets.UTF_8));
    }

    static String render() {
        var keys = new StringBuilder();
        var values = new StringBuilder();
        var count = 0;
        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
            if (!isCodePoint(cp) || (cp >= S_BASE && cp < S_BASE + S_COUNT)) {
                continue;
            }
            var own = new String(Character.toChars(cp));
            var unmarked = unmarked(cp);
            if (unmarked.equals(own)) {
                continue;
            }
            keys.append(own);
            values.append(unmarked)
                    .append('\u0001');
            count++;
        }
        var out = new StringBuilder();
        out.append("""
                package br.com.wdc.framework.commons.lang;

                /**
                 * What {@link Words#TABLE} takes the marks off with: the canonical decomposition (NFD) of each code point, its
                 * combining marks removed, as the JVM's {@code java.text.Normalizer} gives it. Written by {@code FoldTableTest},
                 * which proves it for every code point: do not edit it by hand.
                 */
                final class FoldTable {

                    /** How many code points the table holds. */
                    static final int SIZE = %d;

                    /** The code points whose decomposition, marks removed, is not themselves (Hangul's aside), ascending. */
                    private static final String KEYS = ""
                """.formatted(count));
        literal(out, keys.toString());
        out.append("""
                            ;

                    /** What each of {@link #KEYS} becomes, in its order, each ended by U+0001; nothing for a mark. */
                    private static final String VALUES = ""
                """);
        literal(out, values.toString());
        out.append("""
                            ;

                    private static final int S_BASE = 0xAC00;
                    private static final int L_BASE = 0x1100;
                    private static final int V_BASE = 0x1161;
                    private static final int T_BASE = 0x11A7;
                    private static final int V_COUNT = 21;
                    private static final int T_COUNT = 28;
                    private static final int N_COUNT = V_COUNT * T_COUNT;
                    private static final int S_COUNT = 19 * N_COUNT;

                    private static final int[] CODE_POINTS = new int[SIZE];
                    private static final String[] UNMARKED = new String[SIZE];

                    static {
                        var k = 0;
                        for (int i = 0; i < KEYS.length(); i += Character.charCount(KEYS.codePointAt(i))) {
                            CODE_POINTS[k++] = KEYS.codePointAt(i);
                        }
                        var v = 0;
                        var start = 0;
                        for (int i = 0; i < VALUES.length(); i++) {
                            if (VALUES.charAt(i) == '\\u0001') {
                                UNMARKED[v++] = VALUES.substring(start, i);
                                start = i + 1;
                            }
                        }
                    }

                    private FoldTable() {
                    }

                    /** The text's canonical decomposition, its combining marks removed. */
                    static String unmark(String text) {
                        StringBuilder out = null;
                        for (int i = 0; i < text.length();) {
                            var cp = text.codePointAt(i);
                            var size = Character.charCount(cp);
                            String unmarked = null;
                            if (cp >= S_BASE && cp < S_BASE + S_COUNT) {
                                unmarked = hangul(cp - S_BASE);
                            } else {
                                var at = java.util.Arrays.binarySearch(CODE_POINTS, cp);
                                if (at >= 0) {
                                    unmarked = UNMARKED[at];
                                }
                            }
                            if (unmarked != null && out == null) {
                                out = new StringBuilder(text.length());
                                out.append(text, 0, i);
                            }
                            if (out != null) {
                                if (unmarked != null) {
                                    out.append(unmarked);
                                } else {
                                    out.appendCodePoint(cp);
                                }
                            }
                            i += size;
                        }
                        return out == null ? text : out.toString();
                    }

                    /** A Hangul syllable's jamo, by Unicode's rule ({@code s} counted from U+AC00). */
                    private static String hangul(int s) {
                        var out = new StringBuilder(3);
                        out.append((char) (L_BASE + s / N_COUNT));
                        out.append((char) (V_BASE + (s % N_COUNT) / T_COUNT));
                        var t = s % T_COUNT;
                        if (t != 0) {
                            out.append((char) (T_BASE + t));
                        }
                        return out.toString();
                    }
                }
                """);
        return out.toString();
    }

    /** The text as Java string literals of 16 code points a line, every character not printable ASCII escaped. */
    private static void literal(StringBuilder out, String text) {
        var line = new StringBuilder();
        var n = 0;
        for (int i = 0; i < text.length(); i++) {
            var c = text.charAt(i);
            if (c >= 0x20 && c < 0x7F && c != '"' && c != '\\') {
                line.append(c);
            } else {
                line.append(String.format("\\u%04X", (int) c));
            }
            if (!Character.isHighSurrogate(c) && ++n == 16) {
                out.append("            + \"")
                        .append(line)
                        .append("\"\n");
                line.setLength(0);
                n = 0;
            }
        }
        if (line.length() > 0) {
            out.append("            + \"")
                    .append(line)
                    .append("\"\n");
        }
    }
}
