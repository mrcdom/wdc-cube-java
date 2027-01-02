package br.com.wdc.framework.codegen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Generates the design tokens' code for every view technology from a {@code tokens.json} (W3C Design Tokens format):
 * the palette, the spacing, the radii and the type.
 *
 * <p>
 * It writes, each target optional: a Java class (Java 8 syntax), in one or more packages; Sass ({@code _tokens.scss}:
 * variables and a mixin of CSS custom properties); a Dart class; and CSS custom properties, in {@code :root}.
 * </p>
 *
 * <p>
 * <b>Modes.</b> A mode ({@code dark}, {@code compact}) is a file beside the tokens, {@code tokens.<mode>.json}, with
 * only the tokens it changes, each of the base and of its type. The CSS writes, after {@code :root}, one rule per mode
 * under the selector the configuration gives ({@code [data-theme="dark"]}, {@code [data-density="compact"]}); the
 * other targets hold the base.
 * </p>
 *
 * <pre>
 * var config = new GenerateDesignTokens.Config(base)
 *         .withSource(Path.of("petshop.design/src/main/tokens/tokens.json"))
 *         .withPrefix("petshop")
 *         .withCss(Path.of("petshop.shell.solid/src/generated/tokens.css"))
 *         .withMode("dark", "[data-theme=\"dark\"]")
 *         .withMode("compact", "[data-density=\"compact\"]");
 * GenerateDesignTokens.render(config).write();
 * </pre>
 */
public final class GenerateDesignTokens {

    /** What the generator reads and where it writes, each path from {@code base}. */
    public static final class Config {

        private final Path base;
        private Path source;
        private String sourceLabel;
        private String prefix = "app";
        private String className = "Tokens";
        private String title = "The design tokens";
        private final Map<Path, String> java = new LinkedHashMap<>();
        private final List<Path> scss = new ArrayList<>();
        private Path dart;
        private Path css;
        private final Map<String, String> modes = new LinkedHashMap<>();

        /** A configuration whose paths are taken from {@code base}. */
        public Config(Path base) {
            this.base = base.toAbsolutePath().normalize();
        }

        public Path base() {
            return base;
        }

        /** The tokens: a W3C Design Tokens file. */
        public Config withSource(Path source) {
            this.source = source;
            return this;
        }

        public Path source() {
            return source;
        }

        /** How the generated files' notice names the tokens; without it, their path. */
        public Config withSourceLabel(String label) {
            this.sourceLabel = label;
            return this;
        }

        public String sourceLabel() {
            return sourceLabel != null ? sourceLabel : source.toString().replace('\\', '/');
        }

        /** The prefix of the CSS custom properties ({@code --<prefix>-color-primary}) and of the Sass mixin. */
        public Config withPrefix(String prefix) {
            this.prefix = prefix;
            return this;
        }

        public String prefix() {
            return prefix;
        }

        /** The simple name of the Java and Dart classes. */
        public Config withClassName(String simpleName) {
            this.className = simpleName;
            return this;
        }

        public String className() {
            return className;
        }

        /** How the classes' doc starts: "The design tokens". */
        public Config withTitle(String title) {
            this.title = title;
            return this;
        }

        public String title() {
            return title;
        }

        /** A Java class: its folder and its package. */
        public Config withJava(Path folder, String javaPackage) {
            this.java.put(folder, javaPackage);
            return this;
        }

        /** A Sass file. */
        public Config withScss(Path file) {
            this.scss.add(file);
            return this;
        }

        /** The Dart file. */
        public Config withDart(Path file) {
            this.dart = file;
            return this;
        }

        /** The CSS file. */
        public Config withCss(Path file) {
            this.css = file;
            return this;
        }

        /** A mode of the CSS: {@code tokens.<name>.json} beside the tokens, written under {@code selector}. */
        public Config withMode(String name, String selector) {
            this.modes.put(name, selector);
            return this;
        }

        public Map<String, String> modes() {
            return Collections.unmodifiableMap(modes);
        }
    }

    private final Config config;

    private final String notice;

    private final String prefix;

    /** One token, flattened: its group path ({@code color}, {@code font.size}), its name, type and value. */
    public record Token(String group, String name, String type, String value, String description) {

        /** {@code color-primary-light}, {@code font-size-md}. */
        public String kebab() {
            return (group + "." + name).replace('.', '-').replaceAll("([a-z0-9])([A-Z])", "$1-$2").toLowerCase();
        }

        /** {@code COLOR_PRIMARY_LIGHT}. */
        String constant() {
            return kebab().replace('-', '_').toUpperCase();
        }

        /** {@code primaryLight} for colors, {@code spaceMd}, {@code fontSizeMd}. */
        String camel() {
            var parts = (group.equals("color") ? name : group + "." + name).split("\\.");
            var sb = new StringBuilder(parts[0]);
            for (int i = 1; i < parts.length; i++) {
                sb.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
            }
            return sb.toString();
        }

        /** The number of a dimension ({@code 16px} → 16). */
        int pixels() {
            return Integer.parseInt(value.replace("px", "").trim());
        }
    }

    private GenerateDesignTokens(Config config) {
        this.config = config;
        this.prefix = config.prefix();
        this.notice = "Generated by GenerateDesignTokens from " + config.sourceLabel()
                + ": do not edit, change the tokens and run it again.";
    }

    /** Every file of the configured targets, by its path from the configuration's base. */
    public static GeneratedFiles render(Config config) {
        if (config.source() == null) {
            throw new IllegalStateException("The design tokens need their source");
        }
        return new GenerateDesignTokens(config).render();
    }

    private GeneratedFiles render() {
        var source = config.base().resolve(config.source());
        var tokens = read(source);
        var out = new LinkedHashMap<Path, String>();
        for (var java : config.java.entrySet()) {
            out.put(java.getKey().resolve(config.className() + ".java"), java(java.getValue(), tokens));
        }
        var scss = scss(tokens);
        for (var path : config.scss) {
            out.put(path, scss);
        }
        if (config.dart != null) {
            out.put(config.dart, dart(tokens));
        }
        if (config.css != null) {
            var css = new StringBuilder("/* ").append(notice).append(" */\n").append(cssVariables(tokens));
            for (var mode : config.modes().entrySet()) {
                css.append("\n").append(mode.getValue()).append(" {\n");
                for (var token : modeTokens(source, mode.getKey(), tokens)) {
                    css.append("  --").append(prefix).append("-").append(token.kebab()).append(": ").append(css(token))
                            .append(";\n");
                }
                css.append("}\n");
            }
            out.put(config.css, css.toString());
        }
        return new GeneratedFiles("GenerateDesignTokens", config.base(), out, List.of());
    }

    /** The tokens of a mode, in the base's order, each refused unless the base has it with the same type. */
    private static List<Token> modeTokens(Path source, String mode, List<Token> base) {
        var name = source.getFileName().toString();
        var stem = name.endsWith(".json") ? name.substring(0, name.length() - ".json".length()) : name;
        var file = source.resolveSibling(stem + "." + mode + ".json");
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("The mode " + mode + " has no file: " + file);
        }
        var byName = new LinkedHashMap<String, Token>();
        for (var token : read(file)) {
            byName.put(token.kebab(), token);
        }
        var out = new ArrayList<Token>();
        for (var token : base) {
            var changed = byName.remove(token.kebab());
            if (changed != null) {
                if (!changed.type().equals(token.type())) {
                    throw new IllegalStateException("The mode " + mode + " makes " + token.kebab() + " a " + changed.type()
                            + ", the base a " + token.type());
                }
                out.add(changed);
            }
        }
        if (!byName.isEmpty()) {
            throw new IllegalStateException("The mode " + mode + " has tokens the base has not: " + byName.keySet());
        }
        return out;
    }

    // :: Reading

    public static List<Token> read(Path file) {
        try {
            var root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            var tokens = new ArrayList<Token>();
            flatten("", root, null, tokens);
            requireNames(file, tokens);
            return tokens;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** No two tokens share a name in the code: in the CSS the last would win, and nothing would say so. */
    private static void requireNames(Path file, List<Token> tokens) {
        var byName = new HashMap<String, Token>();
        for (var token : tokens) {
            var other = byName.put(token.kebab(), token);
            if (other != null) {
                throw new IllegalStateException("Two tokens named " + token.kebab() + " in " + file.getFileName() + ": "
                        + other.group() + "." + other.name() + " and " + token.group() + "." + token.name());
            }
        }
    }

    private static void flatten(String path, JsonObject node, String inheritedType, List<Token> out) {
        var type = node.has("$type") ? node.get("$type").getAsString() : inheritedType;
        for (var entry : node.entrySet()) {
            var name = entry.getKey();
            if (name.startsWith("$") || !entry.getValue().isJsonObject()) {
                continue;
            }
            var child = entry.getValue().getAsJsonObject();
            if (child.has("$value")) {
                var childType = child.has("$type") ? child.get("$type").getAsString() : type;
                if (childType == null) {
                    throw new IllegalStateException("A token without a type: " + path + "." + name);
                }
                var description = child.has("$description") ? child.get("$description").getAsString() : null;
                out.add(new Token(path, name, childType, value(child.get("$value"), childType), description));
            } else {
                flatten(path.isEmpty() ? name : path + "." + name, child, type, out);
            }
        }
    }

    private static String value(JsonElement value, String type) {
        if (type.equals("fontFamily") && value.isJsonArray()) {
            var names = new ArrayList<String>();
            value.getAsJsonArray().forEach(e -> names.add(e.getAsString()));
            return String.join(", ", names);
        }
        var text = value.getAsString();
        if (type.equals("color") && !text.matches("#[0-9a-fA-F]{6}")) {
            throw new IllegalStateException("A color is #rrggbb: " + text);
        }
        if (type.equals("dimension") && !text.matches("\\d+px")) {
            throw new IllegalStateException("A dimension is whole pixels: " + text);
        }
        return type.equals("color") ? text.toLowerCase() : text;
    }

    // :: CSS

    /** {@code :root { --<prefix>-color-primary: #0d66d0; ... }}. */
    String cssVariables(List<Token> tokens) {
        var sb = new StringBuilder(":root {\n");
        for (var token : tokens) {
            sb.append("  --").append(prefix).append("-").append(token.kebab()).append(": ").append(css(token)).append(";\n");
        }
        return sb.append("}\n").toString();
    }

    private static String css(Token token) {
        if (token.type().equals("fontFamily")) {
            var names = new ArrayList<String>();
            for (var name : token.value().split(",\\s*")) {
                names.add(name.contains(" ") ? "\"" + name + "\"" : name);
            }
            return String.join(", ", names);
        }
        return token.value();
    }

    private String scss(List<Token> tokens) {
        var sb = new StringBuilder("// ").append(notice).append("\n\n");
        for (var token : tokens) {
            if (token.description() != null) {
                sb.append("// ").append(token.description()).append("\n");
            }
            sb.append("$").append(token.kebab()).append(": ").append(css(token)).append(";\n");
        }
        sb.append("\n// The tokens as CSS custom properties (--").append(prefix).append("-...), for the web views: @include ")
                .append(prefix).append("-token-variables;\n");
        sb.append("@mixin ").append(prefix).append("-token-variables {\n");
        for (var token : tokens) {
            sb.append("  --").append(prefix).append("-").append(token.kebab()).append(": #{$").append(token.kebab()).append("};\n");
        }
        return sb.append("}\n").toString();
    }

    // :: Java

    private String java(String pkg, List<Token> tokens) {
        var sb = new StringBuilder("// @formatter:off\n// ").append(notice).append("\npackage ").append(pkg).append(";\n\n");
        sb.append("/**\n * ").append(config.title()).append(": colors as {@code 0xRRGGBB} (and {@code _HEX}), spacing, radii and font\n");
        sb.append(" * sizes in pixels, font weights, the font family; {@link #CSS_VARIABLES}, the same as CSS custom properties.\n */\n");
        sb.append("public final class ").append(config.className()).append(" {\n\n    private ").append(config.className())
                .append("() {\n    }\n\n");
        for (var token : tokens) {
            if (token.description() != null) {
                sb.append("    /** ").append(token.description()).append(" */\n");
            }
            switch (token.type()) {
            case "color" -> {
                sb.append("    public static final int ").append(token.constant()).append(" = 0x")
                        .append(token.value().substring(1)).append(";\n");
                sb.append("    public static final String ").append(token.constant()).append("_HEX = ")
                        .append(CodeText.javaString(token.value())).append(";\n");
            }
            case "dimension" -> sb.append("    public static final int ").append(token.constant()).append(" = ")
                    .append(token.pixels()).append(";\n");
            case "fontWeight" -> sb.append("    public static final int ").append(token.constant()).append(" = ")
                    .append(token.value()).append(";\n");
            default -> sb.append("    public static final String ").append(token.constant()).append(" = ")
                    .append(CodeText.javaString(token.value())).append(";\n");
            }
        }
        sb.append("\n    /** The tokens as CSS custom properties ({@code --").append(prefix)
                .append("-color-primary}, ...), in a {@code :root} rule. */\n");
        sb.append("    public static final String CSS_VARIABLES = ");
        var lines = cssVariables(tokens).split("\n");
        for (int i = 0; i < lines.length; i++) {
            sb.append(i == 0 ? "" : "\n            + ").append(CodeText.javaString(lines[i] + "\n"));
        }
        sb.append(";\n}\n");
        return sb.toString();
    }

    // :: Dart

    private String dart(List<Token> tokens) {
        var sb = new StringBuilder("// ").append(notice).append("\n\nimport 'package:flutter/painting.dart';\n\n");
        sb.append("/// ").append(config.title()).append(": colors, spacing, radii and font sizes in logical pixels, weights, family.\n");
        sb.append("abstract final class ").append(config.className()).append(" {\n");
        for (var token : tokens) {
            if (token.description() != null) {
                sb.append("  /// ").append(token.description()).append("\n");
            }
            switch (token.type()) {
            case "color" -> sb.append("  static const Color ").append(token.camel()).append(" = Color(0xFF")
                    .append(token.value().substring(1).toUpperCase()).append(");\n");
            case "dimension" -> sb.append("  static const double ").append(token.camel()).append(" = ")
                    .append(token.pixels()).append(";\n");
            case "fontWeight" -> sb.append("  static const FontWeight ").append(token.camel()).append(" = FontWeight.w")
                    .append(token.value()).append(";\n");
            default -> {
                var names = new ArrayList<String>();
                for (var name : token.value().split(",\\s*")) {
                    names.add(CodeText.dartString(name));
                }
                sb.append("  static const List<String> ").append(token.camel()).append(" = [")
                        .append(String.join(", ", names)).append("];\n");
            }
            }
        }
        return sb.append("}\n").toString();
    }
}
