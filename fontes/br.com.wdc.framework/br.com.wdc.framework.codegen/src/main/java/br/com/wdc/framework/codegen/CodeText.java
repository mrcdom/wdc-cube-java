package br.com.wdc.framework.codegen;

/** Literals of the languages the generators write. */
public final class CodeText {

    private CodeText() {
    }

    /** A Java string literal, ASCII only: anything else as {@code \\uXXXX}. */
    public static String javaString(String s) {
        var sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
            case '"' -> sb.append("\\\"");
            case '\\' -> sb.append("\\\\");
            case '\n' -> sb.append("\\n");
            default -> {
                if (c < 0x20 || c > 0x7e) {
                    sb.append(String.format("\\u%04x", (int) c));
                } else {
                    sb.append(c);
                }
            }
            }
        }
        return sb.append('"')
                .toString();
    }

    /** A TypeScript string literal, in double quotes. */
    public static String jsString(String s) {
        return "\"" + s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n") + "\"";
    }

    /** A Dart string literal, in single quotes, with no interpolation. */
    public static String dartString(String s) {
        return "'" + s.replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("$", "\\$")
                .replace("\n", "\\n") + "'";
    }
}
