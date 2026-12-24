package br.com.wdc.framework.commons.lang;

/**
 * White space as a text typed by a person is trimmed of: what {@link Character#isWhitespace} says, and the no-break
 * spaces it leaves out ({@link Character#isSpaceChar}), so a value copied from a page with a {@code U+00A0} around it
 * reads as the one typed without it.
 */
public final class Spaces {

    private Spaces() {
    }

    /** Whether {@code codePoint} is white space, a no-break space included. */
    public static boolean isSpace(int codePoint) {
        return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint);
    }

    /** Whether {@code text} is {@code null} or holds nothing but white space. */
    public static boolean isBlank(String text) {
        if (text == null) {
            return true;
        }
        for (int i = 0; i < text.length(); i += Character.charCount(text.codePointAt(i))) {
            if (!isSpace(text.codePointAt(i))) {
                return false;
            }
        }
        return true;
    }

    /** {@code text} without the white space around it; {@code null} for {@code null}. */
    public static String strip(String text) {
        if (text == null) {
            return null;
        }
        int start = 0;
        int end = text.length();
        while (start < end && isSpace(text.codePointAt(start))) {
            start += Character.charCount(text.codePointAt(start));
        }
        while (end > start && isSpace(text.codePointBefore(end))) {
            end -= Character.charCount(text.codePointBefore(end));
        }
        return text.substring(start, end);
    }
}
