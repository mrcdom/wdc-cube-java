package br.com.wdc.framework.codegen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * What a Java source file declares, each declaration in its own class: enough of the language to tell which javadoc is
 * whose. A brace, a semicolon or a name inside a comment, a text or a pair of parentheses is none to it.
 */
final class SourceMembers {

    /**
     * A declaration of a class's body, or of the file.
     *
     * @param header what it declares, up to its value or its body, with the comments and the arguments left blank
     * @param javadoc the javadoc right before it; {@code null} when it has none
     * @param body where its body begins, after the brace; {@code -1} when it has none
     */
    private record Member(String header, String javadoc, int body) {
    }

    private final String source;

    /** The source, the same length, with its comments, its texts and what goes between parentheses left blank. */
    private final String code;

    SourceMembers(String source) {
        this.source = source;
        this.code = codeOf(source);
    }

    /** The source as it is. */
    String text() {
        return source;
    }

    /** The javadoc of the class; {@code null} when it has none, or is not here. */
    String javadocOf(Class<?> type) {
        var member = memberOf(type);
        return member == null ? null : member.javadoc();
    }

    /** The javadoc of a field the class itself declares; {@code null} when it has none, or is not here. */
    String javadocOf(Class<?> type, String field) {
        var owner = memberOf(type);
        var name = Pattern.compile("[\\s,]" + Pattern.quote(field) + "\\s*(?:,|$)");
        var member = owner == null ? null : find(owner.body(), header -> name.matcher(withNoTypeArguments(header)).find());
        return member == null ? null : member.javadoc();
    }

    /** Where the class's body begins, after the brace; {@code -1} when the class is not here. */
    int bodyOf(Class<?> type) {
        var member = memberOf(type);
        return member == null ? -1 : member.body();
    }

    private Member memberOf(Class<?> type) {
        var path = new ArrayDeque<Class<?>>();
        for (Class<?> t = type; t != null; t = t.getEnclosingClass()) {
            path.push(t);
        }
        Member member = null;
        for (var step : path) {
            var name = Pattern.compile("\\b(?:class|record|interface|enum)\\s+" + step.getSimpleName() + "\\b");
            member = find(member == null ? 0 : member.body(), header -> name.matcher(header).find());
            if (member == null || member.body() < 0) {
                return null;
            }
        }
        return member;
    }

    private Member find(int from, Predicate<String> accepts) {
        return membersAt(from).stream()
                .filter(member -> accepts.test(member.header()))
                .findFirst()
                .orElse(null);
    }

    /** The declarations from {@code from} to the brace that closes the body it is in, or to the end of the file. */
    private List<Member> membersAt(int from) {
        var members = new ArrayList<Member>();
        int start = from;
        int headerEnd = -1;
        for (int i = from; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '}') {
                break;
            }
            if (c == '=' && headerEnd < 0) {
                headerEnd = i;
            } else if (c == ';') {
                members.add(member(start, headerEnd < 0 ? i : headerEnd, -1));
                start = i + 1;
                headerEnd = -1;
            } else if (c == '{') {
                int close = closeOf(i);
                // the braces of a value (an array, an anonymous class) are part of it: its declaration goes on to the ";"
                if (headerEnd < 0) {
                    members.add(member(start, i, i + 1));
                    start = close + 1;
                }
                i = close;
            }
        }
        return members;
    }

    private Member member(int start, int headerEnd, int body) {
        var before = source.substring(start, headerEnd);
        int close = before.lastIndexOf("*/");
        int open = close < 0 ? -1 : before.lastIndexOf("/*", close - 1);
        boolean isJavadoc = open >= 0 && before.startsWith("/**", open) && close > open + 2;
        return new Member(code.substring(start, headerEnd), isJavadoc ? before.substring(open, close + 2) : null, body);
    }

    private int closeOf(int open) {
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return i;
            }
        }
        return code.length();
    }

    private static String withNoTypeArguments(String header) {
        var out = header;
        for (var next = out.replaceAll("<[^<>]*>", " "); !next.equals(out); next = out.replaceAll("<[^<>]*>", " ")) {
            out = next;
        }
        return out;
    }

    private static String codeOf(String source) {
        var out = new StringBuilder(source.length());
        int parentheses = 0;
        int i = 0;
        while (i < source.length()) {
            int end = endOfCommentOrText(source, i);
            if (end > i) {
                out.repeat(" ", end - i);
                i = end;
                continue;
            }
            char c = source.charAt(i++);
            if (c == ')') {
                parentheses--;
            }
            out.append(parentheses > 0 ? ' ' : c);
            if (c == '(') {
                parentheses++;
            }
        }
        return out.toString();
    }

    /** Where the comment or the text that begins at {@code at} ends; {@code at} when none begins there. */
    private static int endOfCommentOrText(String source, int at) {
        if (source.startsWith("//", at)) {
            return endAt(source, source.indexOf('\n', at), 0);
        }
        if (source.startsWith("/*", at)) {
            return endAt(source, source.indexOf("*/", at + 2), 2);
        }
        var quote = source.startsWith("\"\"\"", at) ? "\"\"\"" : source.substring(at, at + 1);
        if (!quote.startsWith("\"") && !quote.equals("'")) {
            return at;
        }
        for (int i = at + quote.length(); i < source.length(); i++) {
            if (source.charAt(i) == '\\') {
                i++;
            } else if (source.startsWith(quote, i)) {
                return i + quote.length();
            }
        }
        return source.length();
    }

    private static int endAt(String source, int found, int length) {
        return found < 0 ? source.length() : found + length;
    }
}
