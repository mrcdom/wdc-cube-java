package br.com.wdc.framework.codegen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The javadoc of the classes and fields the view contract describes, read from their source files: the generated
 * types carry it, so a view's author reads what each value means where they use it.
 *
 * <p>
 * A class is looked for under each source root by its package; a nested class in the file of its top-level class. A
 * doc is the javadoc right before the declaration, a field's the one in the body of its own class
 * ({@link SourceMembers}). What is not found has no doc.
 * </p>
 */
final class SourceDocs {

    private static final Pattern INLINE_TAG = Pattern.compile("\\{@(?:code|link|linkplain|literal)\\s+([^}]*)}");

    private final List<Path> roots;

    private final Map<Path, SourceMembers> sources = new HashMap<>();

    /** @param roots the source roots to look in, from {@code fontes/} */
    SourceDocs(List<Path> roots) {
        this.roots = roots;
    }

    /** The doc of the class; {@code null} when it has none. */
    String ofClass(Class<?> type) {
        return text(rawOfClass(type));
    }

    private String rawOfClass(Class<?> type) {
        var source = sourceOf(type);
        return source == null ? null : source.javadocOf(type);
    }

    /** The doc of the field of the class (of a record, its component's {@code @param}); {@code null} when none. */
    String ofField(Class<?> type, String field) {
        if (type.isRecord()) {
            var doc = rawOfClass(type);
            if (doc == null) {
                return null;
            }
            var param = Pattern.compile("@param\\s+" + field + "\\s+((?:(?!@\\w)(?!\\*/).)*)", Pattern.DOTALL)
                    .matcher(doc);
            return param.find() ? text("/** " + param.group(1) + " */") : null;
        }
        var source = sourceOf(type);
        return source == null ? null : text(source.javadocOf(type, field));
    }

    /** The doc of the enum's constant: the javadoc right before it; {@code null} when none. */
    String ofConstant(Class<?> type, String constant) {
        var source = sourceOf(type);
        if (source == null) {
            return null;
        }
        int from = source.bodyOf(type);
        if (from < 0) {
            return null;
        }
        var matcher = Pattern.compile("(/\\*\\*(?:(?!\\*/).)*\\*/)\\s*(?:@\\w+(?:\\([^)]*\\))?\\s*)*" + constant
                + "\\s*[,;({}]", Pattern.DOTALL).matcher(source.text());
        // A javadoc cannot hold "*/": the one matched is the one right before the constant
        return matcher.find(from) ? text(matcher.group(1)) : null;
    }

    private SourceMembers sourceOf(Class<?> type) {
        var top = type;
        while (top.getEnclosingClass() != null) {
            top = top.getEnclosingClass();
        }
        var relative = top.getName().replace('.', '/') + ".java";
        for (var root : roots) {
            var file = root.resolve(relative);
            if (Files.isRegularFile(file)) {
                return sources.computeIfAbsent(file, SourceDocs::read);
            }
        }
        return null;
    }

    private static SourceMembers read(Path file) {
        try {
            return new SourceMembers(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The javadoc as one line of plain text: its first sentences, with no tags. */
    static String text(String javadoc) {
        if (javadoc == null) {
            return null;
        }
        var body = javadoc.substring(3, javadoc.length() - 2);
        var out = new StringBuilder();
        for (var line : body.split("\n")) {
            var trimmed = line.strip();
            if (trimmed.startsWith("*")) {
                trimmed = trimmed.substring(1).strip();
            }
            if (trimmed.startsWith("@")) {
                break; // the block tags (@param, @throws...) are not the description
            }
            if (!trimmed.isEmpty()) {
                out.append(out.isEmpty() ? "" : " ").append(trimmed);
            }
        }
        Matcher tags = INLINE_TAG.matcher(out.toString());
        var plain = tags.replaceAll(match -> Matcher.quoteReplacement(match.group(1).replace('#', '.').strip()));
        plain = plain.replaceAll("<[^>]+>", "").replaceAll("\\s+", " ").strip();
        return plain.isEmpty() ? null : plain.replace("*/", "* /");
    }
}
