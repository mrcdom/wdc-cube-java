package br.com.wdc.framework.codegen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import com.google.gson.JsonParser;

/**
 * Generates the UI text catalog's code for every view technology from a catalog folder: one folder per language (the
 * default, and any other found, such as {@code pt-BR}), each with JSON files of key → text with {@code {placeholders}},
 * merged in name order.
 *
 * <p>
 * A placeholder declares the type of its argument: {@code {name}} a text, {@code {name,number}} a plain decimal
 * ({@code 1234.5}) shown with the language's separators, {@code {name,date}} an ISO local date ({@code 2026-12-18})
 * shown with {@code format.date}, {@code {name,datetime}} an ISO instant ({@code 2026-12-18T13:40:00Z}) shown with
 * {@code format.dateTime} in the local time zone, {@code {name,message}} a message of its own, shown in the same
 * language. Two choose a text of their own:
 * </p>
 * <ul>
 * <li>{@code {n, plural, =0 {no pets} one {# pet} other {# pets}}}: a plain decimal; an exact match ({@code =0},
 * {@code =1}) first, then the CLDR category of the number in the language ({@link PluralRules}), then {@code other};
 * {@code #} in the branch is the number, with the language's separators;</li>
 * <li>{@code {x, select, dog {a dog} cat {a cat} other {a pet}}}: a text, such as an enum's name; its branch, else
 * {@code other}.</li>
 * </ul>
 * <p>
 * A branch is a text of its own, with placeholders, another plural or select among them. Every plural and select has
 * {@code other}; every language of a key declares the same placeholders, those in branches included, with the same
 * types, and its own branches (Portuguese says {@code =0} where English says {@code other}). The catalog has the keys
 * the formatting reads: {@code format.groupSeparator}, {@code format.decimalSeparator}, {@code format.date} and
 * {@code format.dateTime}.
 * </p>
 *
 * <p>
 * It writes, each target optional: the texts and their formatting in Java 8 syntax (one or more copies, each in its
 * package), one factory per key in Java (a parameter per placeholder, typed by it: a plural a {@link Number}, a select
 * a {@code String}), the TypeScript runtime and the Dart runtime. The Java factories make the application's
 * {@code Message}, in their package, through {@code Message.of(key, name, value...)}, {@code Message.number},
 * {@code Message.date} and {@code Message.dateTime}.
 * </p>
 *
 * <p>
 * The Java texts keep each language's texts in nested classes of about {@value #BLOCK_KEYS} keys, a key's class chosen
 * by its hash and loaded the first time a key of it is asked, so no generated method or class grows with the catalog. A
 * catalog takes at most {@value #MAX_KEYS} keys; a larger application splits its texts into module catalogs
 * ({@link Config#withModuleOf}), whose texts the application's texts class finds once each is added to it at start.
 * The TypeScript and the Dart keep each language but the default in a file of its own, loaded by
 * {@code loadLanguage(language)}.
 * </p>
 *
 * <pre>
 * var config = new GenerateMessages.Config(base)
 *         .withCatalog(Path.of("petshop.i18n/src/main/catalog"))
 *         .withName("the Pet Shop")
 *         .withTextsClass("PetShopMessages")
 *         .withJavaTexts(Path.of("petshop.i18n/src/main/java/br/com/wdc/petshop/i18n"), "br.com.wdc.petshop.i18n")
 *         .withJavaFactories(Path.of("petshop.i18n/src/main/java/br/com/wdc/petshop/i18n"), "br.com.wdc.petshop.i18n")
 *         .withTypeScript(Path.of("petshop.shell.solid/src/generated/messages.ts"));
 * GenerateMessages.render(config).write();
 * </pre>
 */
public final class GenerateMessages {

    /** The types a placeholder declares after its name; none is a text. */
    public static final List<String> TYPES = List.of("number", "date", "datetime", "message", "plural", "select");

    /** The keys the formatting reads. */
    public static final List<String> FORMAT_KEYS = List.of("format.groupSeparator", "format.decimalSeparator",
            "format.date", "format.dateTime");

    private static final List<String> CATEGORIES = List.of("zero", "one", "two", "few", "many", "other");

    /** What the generator reads and where it writes, each path from {@code base}; every target is optional. */
    public static final class Config {

        private final Path base;
        private Path catalog;
        private String catalogLabel;
        private String defaultLanguage = "en-US";
        private String name = "the application";
        private String textsClass = "Texts";
        private String factoriesClass = "Messages";
        private final Map<Path, String> javaTexts = new LinkedHashMap<>();
        private Path javaFactories;
        private String javaFactoriesPackage;
        private Path typeScript;
        private Path dart;
        private String dartFormatImport = "../utils/format_utils.dart";
        private String rootTexts;
        private String namespace;
        private String messageClass;
        private final Map<String, Path> modules = new LinkedHashMap<>();

        /** A configuration whose paths are taken from {@code base}. */
        public Config(Path base) {
            this.base = base.toAbsolutePath().normalize();
        }

        public Path base() {
            return base;
        }

        /** The catalog: a folder per language, each with JSON files of key → text. */
        public Config withCatalog(Path catalog) {
            this.catalog = catalog;
            return this;
        }

        public Path catalog() {
            return catalog;
        }

        /** How the generated files' notice names the catalog; without it, its path. */
        public Config withCatalogLabel(String label) {
            this.catalogLabel = label;
            return this;
        }

        public String catalogLabel() {
            return catalogLabel != null ? catalogLabel : catalog.toString().replace('\\', '/');
        }

        /** The default language, which every other follows and falls back to: {@code en-US} unless told another. */
        public Config withDefaultLanguage(String language) {
            this.defaultLanguage = language;
            return this;
        }

        public String defaultLanguage() {
            return defaultLanguage;
        }

        /** What the javadoc calls the application: "The UI texts of {@code name} in each language". */
        public Config withName(String name) {
            this.name = name;
            return this;
        }

        public String name() {
            return name;
        }

        /** The simple name of the Java class of the texts. */
        public Config withTextsClass(String simpleName) {
            this.textsClass = simpleName;
            return this;
        }

        public String textsClass() {
            return textsClass;
        }

        /** The simple name of the Java class of the factories. */
        public Config withFactoriesClass(String simpleName) {
            this.factoriesClass = simpleName;
            return this;
        }

        public String factoriesClass() {
            return factoriesClass;
        }

        /** A copy of the Java texts: its folder and its package. */
        public Config withJavaTexts(Path folder, String javaPackage) {
            this.javaTexts.put(folder, javaPackage);
            return this;
        }

        public Map<Path, String> javaTexts() {
            return java.util.Collections.unmodifiableMap(javaTexts);
        }

        /** The Java factories: their folder and their package, where the texts and the application's Message are. */
        public Config withJavaFactories(Path folder, String javaPackage) {
            this.javaFactories = folder;
            this.javaFactoriesPackage = javaPackage;
            return this;
        }

        public Path javaFactories() {
            return javaFactories;
        }

        public String javaFactoriesPackage() {
            return javaFactoriesPackage;
        }

        /** The TypeScript file. */
        public Config withTypeScript(Path file) {
            this.typeScript = file;
            return this;
        }

        public Path typeScript() {
            return typeScript;
        }

        /** The Dart file. */
        public Config withDart(Path file) {
            this.dart = file;
            return this;
        }

        public Path dart() {
            return dart;
        }

        /** The Dart library, relative to the Dart file, that gives {@code formatDatePattern(DateTime, String)}. */
        public Config withDartFormatImport(String uri) {
            this.dartFormatImport = uri;
            return this;
        }

        public String dartFormatImport() {
            return dartFormatImport;
        }

        /**
         * Makes this the catalog of a module of the application: its keys all start with {@code namespace.}, its Java
         * texts class holds only its keys and their texts, and it offers them to the application's texts class
         * ({@code rootTexts}, its full name) through {@code CATALOG}, which the application adds at start. The
         * formatting, the format keys and the clients' files stay the application's catalog's.
         */
        public Config withModuleOf(String rootTexts, String namespace) {
            this.rootTexts = rootTexts;
            this.namespace = namespace;
            return this;
        }

        public String rootTexts() {
            return rootTexts;
        }

        public String namespace() {
            return namespace;
        }

        /** The application's {@code Message}, by its full name, when the factories are in another package. */
        public Config withMessageClass(String fullName) {
            this.messageClass = fullName;
            return this;
        }

        public String messageClass() {
            return messageClass;
        }

        /**
         * A module's catalog, under {@code namespace}, whose texts the clients' files carry with the application's:
         * the TypeScript and the Dart see one catalog.
         */
        public Config withModule(String namespace, Path catalog) {
            this.modules.put(namespace, catalog);
            return this;
        }

        public Map<String, Path> modules() {
            return java.util.Collections.unmodifiableMap(modules);
        }
    }

    /**
     * The most keys a catalog takes: its key constants and its factories are one class each, and a class holds at most
     * 65,535 constants. A larger application splits its texts into module catalogs ({@link Config#withModuleOf}).
     */
    public static final int MAX_KEYS = 10_000;

    /** The keys of one block of texts: each language's texts go in classes of about this many keys. */
    static final int BLOCK_KEYS = 256;

    private final Config config;

    private final String defaultLanguage;

    private final String notice;

    private GenerateMessages(Config config) {
        this.config = config;
        this.defaultLanguage = config.defaultLanguage();
        this.notice = "Generated by GenerateMessages from " + config.catalogLabel()
                + ": do not edit, change the catalog and run it again.";
    }

    /** Every file of the configured targets, by its path from the configuration's base. */
    public static GeneratedFiles render(Config config) {
        if (config.catalog() == null) {
            throw new IllegalStateException("The messages need their catalog");
        }
        return new GenerateMessages(config).render();
    }

    /** The texts of each language of the configured catalog, checked. */
    public static Map<String, Map<String, String>> read(Config config) {
        return new GenerateMessages(config).readCatalog(config.base().resolve(config.catalog()));
    }

    /** The texts of each language of the catalog in {@code dir}, checked, with the default language {@code en-US}. */
    public static Map<String, Map<String, String>> read(Path dir) {
        return new GenerateMessages(new Config(dir).withCatalog(Path.of(""))).readCatalog(dir);
    }

    private GeneratedFiles render() {
        var catalog = readCatalog(config.base().resolve(config.catalog()));
        var keys = catalog.get(defaultLanguage).keySet();
        if (keys.size() > MAX_KEYS) {
            throw new IllegalStateException("The catalog " + config.catalogLabel() + " has " + keys.size()
                    + " keys, and a catalog takes at most " + MAX_KEYS
                    + ": split its texts into module catalogs (Config.withModuleOf)");
        }
        var module = config.namespace() != null;
        if (module) {
            checkModule(config.namespace(), keys, config.catalogLabel());
            if (config.typeScript() != null || config.dart() != null || !config.modules().isEmpty()) {
                throw new IllegalStateException("A module's texts reach the clients through the application's catalog"
                        + " (Config.withModule): " + config.catalogLabel());
            }
        } else {
            var missingFormat = new LinkedHashSet<>(FORMAT_KEYS);
            missingFormat.removeAll(keys);
            if (!missingFormat.isEmpty()) {
                throw new IllegalStateException("The catalog lacks keys the formatting reads: " + missingFormat);
            }
        }
        var out = new LinkedHashMap<Path, String>();
        for (var texts : config.javaTexts().entrySet()) {
            out.put(texts.getKey().resolve(config.textsClass() + ".java"),
                    module ? moduleTexts(texts.getValue(), catalog) : storeMessages(texts.getValue(), catalog));
        }
        if (config.javaFactories() != null) {
            out.put(config.javaFactories().resolve(config.factoriesClass() + ".java"), factories(catalog));
        }
        if (config.typeScript() != null || config.dart() != null) {
            var whole = withModules(catalog);
            if (config.typeScript() != null) {
                out.putAll(typescript(whole));
            }
            if (config.dart() != null) {
                out.putAll(dart(whole));
            }
        }
        return new GeneratedFiles("GenerateMessages", config.base(), out, List.of());
    }

    /** A module's namespace is one camelCase word, and every key of its catalog starts with it. */
    private static void checkModule(String namespace, java.util.Set<String> keys, String label) {
        if (!namespace.matches("[a-z][A-Za-z0-9]*")) {
            throw new IllegalStateException("A module's namespace is one camelCase word: " + namespace);
        }
        for (var key : keys) {
            if (!key.startsWith(namespace + ".")) {
                throw new IllegalStateException("The key " + key + " of " + label + " is not under its module's namespace, "
                        + namespace + ".");
            }
        }
    }

    /** The application's catalog with the texts of its modules, each under its namespace, for the clients. */
    private Map<String, Map<String, String>> withModules(Map<String, Map<String, String>> catalog) {
        if (config.modules().isEmpty()) {
            return catalog;
        }
        var whole = new LinkedHashMap<String, Map<String, String>>();
        catalog.forEach((language, texts) -> whole.put(language, new TreeMap<>(texts)));
        var namespaces = namespaces(catalog.get(defaultLanguage).keySet());
        for (var module : config.modules().entrySet()) {
            var namespace = module.getKey();
            var dir = config.base().resolve(module.getValue());
            var texts = readCatalog(dir);
            checkModule(namespace, texts.get(defaultLanguage).keySet(), dir.toString());
            if (namespaces.contains(namespace)) {
                throw new IllegalStateException("The namespace " + namespace + " of the module " + dir
                        + " is the application's catalog's too");
            }
            if (!catalog.keySet().containsAll(texts.keySet())) {
                throw new IllegalStateException("The module " + dir + " has the languages " + texts.keySet()
                        + ", and the application's catalog only " + catalog.keySet());
            }
            texts.forEach((language, entries) -> whole.get(language).putAll(entries));
        }
        return whole;
    }

    /** The first word of each key. */
    private static java.util.Set<String> namespaces(java.util.Collection<String> keys) {
        var out = new java.util.TreeSet<String>();
        for (var key : keys) {
            var dot = key.indexOf('.');
            out.add(dot < 0 ? key : key.substring(0, dot));
        }
        return out;
    }

    // :: Catalog

    /** The texts of each language, in key order; checked to have the same keys and placeholders. */
    private Map<String, Map<String, String>> readCatalog(Path dir) {
        var catalog = new LinkedHashMap<String, Map<String, String>>();
        for (var language : languagesIn(dir)) {
            var texts = new TreeMap<String, String>();
            var origin = new LinkedHashMap<String, String>();
            try (Stream<Path> files = Files.list(dir.resolve(language))) {
                for (var file : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                    var json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                    for (var entry : json.entrySet()) {
                        var previous = origin.put(entry.getKey(), file.getFileName().toString());
                        if (previous != null) {
                            throw new IllegalStateException(language + ": the key " + entry.getKey() + " is in "
                                    + previous + " and in " + file.getFileName());
                        }
                        texts.put(entry.getKey(), entry.getValue().getAsString());
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            catalog.put(language, texts);
        }
        check(catalog);
        return catalog;
    }

    /** The languages of the catalog, a folder each: the default first, then the others by name. */
    private List<String> languagesIn(Path dir) {
        try (Stream<Path> entries = Files.list(dir)) {
            var found = new ArrayList<>(entries.filter(Files::isDirectory)
                    .map(p -> p.getFileName()
                            .toString())
                    .sorted()
                    .toList());
            if (!found.remove(defaultLanguage)) {
                throw new IllegalStateException("The catalog has no " + defaultLanguage + ": " + dir);
            }
            found.add(0, defaultLanguage);
            return found;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void check(Map<String, Map<String, String>> catalog) {
        var reference = catalog.get(defaultLanguage);
        for (var language : catalog.keySet()) {
            PluralRules.of(language);
            for (var entry : catalog.get(language).entrySet()) {
                try {
                    placeholders(entry.getValue());
                } catch (IllegalStateException e) {
                    throw new IllegalStateException(language + ": " + entry.getKey() + ": " + e.getMessage(), e);
                }
            }
        }
        for (var language : catalog.keySet().stream().skip(1).toList()) {
            var texts = catalog.get(language);
            var missing = new LinkedHashSet<>(reference.keySet());
            missing.removeAll(texts.keySet());
            var extra = new LinkedHashSet<>(texts.keySet());
            extra.removeAll(reference.keySet());
            if (!missing.isEmpty() || !extra.isEmpty()) {
                throw new IllegalStateException(language + ": missing keys " + missing + ", keys not in "
                        + defaultLanguage + " " + extra);
            }
            for (var key : reference.keySet()) {
                var expected = placeholders(reference.get(key));
                var actual = placeholders(texts.get(key));
                if (!expected.equals(actual)) {
                    throw new IllegalStateException(language + ": the placeholders of " + key + " " + actual
                            + " differ from " + defaultLanguage + "'s " + expected);
                }
            }
        }
        for (var key : reference.keySet()) {
            if (!key.matches("[a-z][A-Za-z0-9]*(\\.[a-z][A-Za-z0-9]*)*")) {
                throw new IllegalStateException("A key is dotted camelCase words: " + key);
            }
        }
        // two keys that give the same accessor ("cart.title" and "cartTitle") would make code that does not compile
        var byAccessor = new HashMap<String, String>();
        for (var key : reference.keySet()) {
            var other = byAccessor.put(constant(key), key);
            if (other != null) {
                throw new IllegalStateException("The keys " + other + " and " + key + " give the same accessor, "
                        + constant(key));
            }
        }
    }

    /**
     * The placeholders of a text, those in the branches of a plural or a select included, in order of first use: name
     * → type ({@code text} when it declares none). A type not in {@link #TYPES} ({@code text} among them: a text
     * declares none), a name used with two types, a brace that does not close or closes nothing, a plural or a select
     * without {@code other}, or a plural branch that is neither {@code =<number>} nor a CLDR category, is refused.
     */
    public static Map<String, String> placeholders(String text) {
        var names = new LinkedHashMap<String, String>();
        scan(text, 0, text.length(), names, text);
        return names;
    }

    private static void scan(String text, int from, int to, Map<String, String> names, String whole) {
        int i = from;
        while (i < to) {
            char c = text.charAt(i);
            if (c == '}') {
                throw new IllegalStateException("A } closes no placeholder: " + whole);
            }
            if (c == '{') {
                int close = closing(text, i, to);
                if (close < 0) {
                    throw new IllegalStateException("A { that does not close: " + whole);
                }
                placeholder(text.substring(i + 1, close), names, whole);
                i = close + 1;
            } else {
                i++;
            }
        }
    }

    /** The index of the brace that closes the one at {@code open}, before {@code to}; -1 when none does. */
    private static int closing(String text, int open, int to) {
        int depth = 0;
        for (int i = open; i < to; i++) {
            char c = text.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    private static void placeholder(String inner, Map<String, String> names, String whole) {
        int comma = inner.indexOf(',');
        var name = (comma < 0 ? inner : inner.substring(0, comma)).trim();
        if (!name.matches("[A-Za-z][A-Za-z0-9]*")) {
            throw new IllegalStateException("The placeholder {" + inner + "} has no name: " + whole);
        }
        String type = "text";
        if (comma >= 0) {
            var rest = inner.substring(comma + 1);
            int second = rest.indexOf(',');
            type = (second < 0 ? rest : rest.substring(0, second)).trim();
            if (!TYPES.contains(type)) {
                throw new IllegalStateException("The placeholder {" + inner + "} has a type not in " + TYPES + ": "
                        + whole);
            }
            boolean choice = type.equals("plural") || type.equals("select");
            if (choice != second >= 0) {
                throw new IllegalStateException(choice
                        ? "The " + type + " {" + name + "} has no branches: " + whole
                        : "The placeholder {" + inner + "} has something after its type: " + whole);
            }
            record(names, name, type, whole);
            if (choice) {
                branches(rest.substring(second + 1), type, names, whole);
            }
            return;
        }
        record(names, name, type, whole);
    }

    private static void record(Map<String, String> names, String name, String type, String whole) {
        var previous = names.put(name, type);
        if (previous != null && !previous.equals(type)) {
            throw new IllegalStateException("The placeholder {" + name + "} is a " + previous + " and a " + type + ": "
                    + whole);
        }
    }

    private static void branches(String spec, String type, Map<String, String> names, String whole) {
        var selectors = new HashSet<String>();
        int i = 0;
        while (true) {
            while (i < spec.length() && Character.isWhitespace(spec.charAt(i))) {
                i++;
            }
            if (i >= spec.length()) {
                break;
            }
            int start = i;
            while (i < spec.length() && spec.charAt(i) != '{' && !Character.isWhitespace(spec.charAt(i))) {
                i++;
            }
            var selector = spec.substring(start, i);
            while (i < spec.length() && Character.isWhitespace(spec.charAt(i))) {
                i++;
            }
            if (selector.isEmpty() || i >= spec.length() || spec.charAt(i) != '{') {
                throw new IllegalStateException("The " + type + " branch " + selector + " has no {text}: " + whole);
            }
            if (type.equals("plural") ? !selector.matches("=\\d+(\\.\\d+)?") && !CATEGORIES.contains(selector)
                    : !selector.matches("[A-Za-z0-9_-]+")) {
                throw new IllegalStateException("The " + type + " branch " + selector + " is not one: " + whole);
            }
            if (!selectors.add(selector)) {
                throw new IllegalStateException("The " + type + " branch " + selector + " is there twice: " + whole);
            }
            int close = closing(spec, i, spec.length());
            if (close < 0) {
                throw new IllegalStateException("A { that does not close: " + whole);
            }
            scan(spec, i + 1, close, names, whole);
            i = close + 1;
        }
        if (!selectors.contains("other")) {
            throw new IllegalStateException("The " + type + " has no other: " + whole);
        }
    }

    // :: Java

    private String storeMessages(String pkg, Map<String, Map<String, String>> catalog) {
        var sb = new StringBuilder();
        sb.append("// @formatter:off\n// ").append(notice).append("\npackage ").append(pkg).append(";\n\n");
        sb.append("import java.util.HashMap;\nimport java.util.Map;\n\n");
        var keys = catalog.get(defaultLanguage).keySet();
        sb.append("/**\n * The UI texts of ").append(config.name()).append(" in each language, by key, and their formatting: placeholders are replaced by\n");
        sb.append(" * the arguments of the same name, formatted by the type they declare. A language is chosen from a tag\n");
        sb.append(" * ({@code pt-BR}, {@code pt}, {@code en}); a key a language lacks falls back to the default language's text, then\n");
        sb.append(" * to the key itself.\n */\n");
        sb.append("public final class ").append(config.textsClass()).append(" {\n\n");
        sb.append("    /** The default language. */\n    public static final String DEFAULT_LANGUAGE = \"")
                .append(defaultLanguage).append("\";\n\n");
        sb.append("    /** The languages of the catalog, the default first. */\n    public static final String[] LANGUAGES = { ");
        sb.append(String.join(", ", catalog.keySet().stream().map(GenerateMessages::javaString).toList())).append(" };\n\n");
        languageEnum(sb, catalog.keySet());
        for (var key : catalog.get(defaultLanguage).keySet()) {
            sb.append("    public static final String ").append(constant(key)).append(" = ").append(javaString(key))
                    .append(";\n");
        }
        sb.append("\n    /** The first word of the keys of this catalog: a module's namespace is none of them. */\n");
        sb.append("    private static final String[] NAMESPACES = { ");
        sb.append(String.join(", ", namespaces(keys).stream().map(GenerateMessages::javaString).toList())).append(" };\n");
        sb.append("""

                    /**
                     * The texts of a module of the application, whose keys all start with its namespace and a dot. The application
                     * adds each module's at start ({@link #add}), and {@link #text} finds a key in the module its namespace names.
                     */
                    public interface Catalog {

                        /** The first word of every key of the module. */
                        String namespace();

                        /** The languages of the module, the default first. */
                        String[] languages();

                        /** The text of {@code key} in {@code language}, one of {@link #languages()}; {@code null} when it has none. */
                        String text(String language, String key);
                    }

                    private static volatile Map<String, Catalog> modules = new HashMap<String, Catalog>();

                """);
        sb.append("    private ").append(config.textsClass()).append("() {\n    }\n");
        sb.append("""

                    /**
                     * Adds a module's texts: its keys are found from now on. A namespace this catalog's keys use, one already added,
                     * or a language this catalog does not have is refused.
                     */
                    public static synchronized void add(Catalog catalog) {
                        String namespace = catalog.namespace();
                        for (String own : NAMESPACES) {
                            if (own.equals(namespace)) {
                                throw new IllegalArgumentException("The namespace " + namespace + " is the application's catalog's");
                            }
                        }
                        if (modules.containsKey(namespace)) {
                            throw new IllegalArgumentException("The namespace " + namespace + " is added already");
                        }
                        for (String language : catalog.languages()) {
                            boolean found = false;
                            for (String own : LANGUAGES) {
                                found |= own.equals(language);
                            }
                            if (!found) {
                                throw new IllegalArgumentException("The module " + namespace + " has the language " + language
                                        + ", which the application's catalog has not");
                            }
                        }
                        Map<String, Catalog> next = new HashMap<String, Catalog>(modules);
                        next.put(namespace, catalog);
                        modules = next;
                    }

                    /** The text of {@code key} in {@code language}, in this catalog or in its module's; {@code null} when none has it. */
                    private static String find(String language, String key) {
                        String text = own(language, key);
                        if (text != null) {
                            return text;
                        }
                        int dot = key.indexOf('.');
                        Catalog module = dot > 0 ? modules.get(key.substring(0, dot)) : null;
                        return module != null ? module.text(language, key) : null;
                    }
                """);
        blocks(sb, catalog);
        sb.append("""

                    /** The catalog's language for a tag: the exact one, else the first with the same language, else the default. */
                    public static String language(String tag) {
                        if (tag == null || tag.isEmpty()) {
                            return DEFAULT_LANGUAGE;
                        }
                        String normalized = tag.replace('_', '-');
                        for (String language : LANGUAGES) {
                            if (language.equalsIgnoreCase(normalized)) {
                                return language;
                            }
                        }
                        int dash = normalized.indexOf('-');
                        String base = dash < 0 ? normalized : normalized.substring(0, dash);
                        for (String language : LANGUAGES) {
                            if (language.toLowerCase().startsWith(base.toLowerCase() + "-")) {
                                return language;
                            }
                        }
                        return DEFAULT_LANGUAGE;
                    }

                    /** The text of {@code key} in the language of {@code tag}, its placeholders as they are. */
                    public static String text(String tag, String key) {
                        String language = language(tag);
                        String text = find(language, key);
                        if (text == null && !language.equals(DEFAULT_LANGUAGE)) {
                            text = find(DEFAULT_LANGUAGE, key);
                        }
                        return text != null ? text : key;
                    }

                    /**
                     * The text of {@code key} in the language of {@code tag}, each placeholder replaced by its argument, formatted
                     * by the type the placeholder declares: {@code {name}} as it is, {@code {name,number}} a plain decimal with the
                     * language's separators, {@code {name,date}} an ISO local date with {@code format.date},
                     * {@code {name,datetime}} an ISO instant with {@code format.dateTime} in the default time zone,
                     * {@code {name,message}} a message of its own in the same language. {@code {n, plural, =0 {...} one {...}
                     * other {...}}} shows the branch of the exact match, else of the number's plural category in the language,
                     * else {@code other}, its {@code #} the number; {@code {x, select, a {...} other {...}}} the branch of the
                     * value, else {@code other}. An argument is a string, or a nested message as it travels
                     * ({@code {"key": ..., "args": {...}}}); a {@code null} shows as nothing, and a value that does not read as
                     * its type shows as it is. A placeholder without an argument stays as it is.
                     */
                    public static String format(String tag, String key, Map<String, ?> args) {
                        String text = text(tag, key);
                        if (args == null || args.isEmpty() || text.indexOf('{') < 0) {
                            return text;
                        }
                        return render(tag, text, args, null);
                    }

                    /** {@code text} with its placeholders replaced; {@code pound}, inside a plural, is what {@code #} shows. */
                    private static String render(String tag, String text, Map<String, ?> args, String pound) {
                        StringBuilder out = new StringBuilder(text.length() + 16);
                        int i = 0;
                        while (i < text.length()) {
                            char c = text.charAt(i);
                            if (c == '#' && pound != null) {
                                out.append(pound);
                                i++;
                                continue;
                            }
                            int close = c == '{' ? closing(text, i) : -1;
                            if (close > i) {
                                String piece = placeholder(tag, text.substring(i + 1, close), args, pound);
                                out.append(piece != null ? piece : text.substring(i, close + 1));
                                i = close + 1;
                                continue;
                            }
                            out.append(c);
                            i++;
                        }
                        return out.toString();
                    }

                    /** The index of the brace that closes the one at {@code open}; -1 when none does. */
                    private static int closing(String text, int open) {
                        int depth = 0;
                        for (int i = open; i < text.length(); i++) {
                            char c = text.charAt(i);
                            if (c == '{') {
                                depth++;
                            } else if (c == '}' && --depth == 0) {
                                return i;
                            }
                        }
                        return -1;
                    }

                    /** A placeholder's text, from what is inside its braces; {@code null} when it has no argument. */
                    private static String placeholder(String tag, String inner, Map<String, ?> args, String pound) {
                        int comma = inner.indexOf(',');
                        String name = (comma < 0 ? inner : inner.substring(0, comma)).trim();
                        if (!args.containsKey(name)) {
                            return null;
                        }
                        Object value = args.get(name);
                        if (comma < 0) {
                            return argument(tag, "", value);
                        }
                        String rest = inner.substring(comma + 1);
                        int second = rest.indexOf(',');
                        String type = (second < 0 ? rest : rest.substring(0, second)).trim();
                        if (second < 0 || !"plural".equals(type) && !"select".equals(type)) {
                            return argument(tag, type, value);
                        }
                        Map<String, String> branches = branches(rest.substring(second + 1));
                        String plain = value == null ? "" : String.valueOf(value);
                        if ("select".equals(type)) {
                            String branch = branches.get(plain);
                            return render(tag, branch != null ? branch : orEmpty(branches.get("other")), args, pound);
                        }
                        String branch = branches.get("=" + plainNumber(plain));
                        if (branch == null) {
                            branch = branches.get(pluralCategory(tag, plain));
                        }
                        if (branch == null) {
                            branch = branches.get("other");
                        }
                        return render(tag, orEmpty(branch), args, numberText(tag, plain));
                    }

                    /** The branches of a plural or a select: selector → text. */
                    private static Map<String, String> branches(String spec) {
                        Map<String, String> out = new HashMap<String, String>();
                        int i = 0;
                        while (i < spec.length()) {
                            while (i < spec.length() && Character.isWhitespace(spec.charAt(i))) {
                                i++;
                            }
                            int start = i;
                            while (i < spec.length() && spec.charAt(i) != '{' && !Character.isWhitespace(spec.charAt(i))) {
                                i++;
                            }
                            String selector = spec.substring(start, i);
                            while (i < spec.length() && Character.isWhitespace(spec.charAt(i))) {
                                i++;
                            }
                            int close = i < spec.length() && spec.charAt(i) == '{' ? closing(spec, i) : -1;
                            if (close < 0) {
                                break;
                            }
                            out.put(selector, spec.substring(i + 1, close));
                            i = close + 1;
                        }
                        return out;
                    }

                    private static String orEmpty(String text) {
                        return text != null ? text : "";
                    }

                    /** A plain decimal without the zeros that end its fraction ({@code 1.50} → {@code 1.5}, {@code 2.0} → {@code 2}). */
                    private static String plainNumber(String value) {
                        int dot = value.indexOf('.');
                        if (dot < 0) {
                            return value;
                        }
                        int end = value.length();
                        while (end > dot + 1 && value.charAt(end - 1) == '0') {
                            end--;
                        }
                        return value.substring(0, end == dot + 1 ? dot : end);
                    }

                    /**
                     * The text of a message as it travels ({@code {"key": ..., "args": {...}}}, its nested messages alike) in
                     * the language of {@code tag}; empty for a value that is not one.
                     */
                    public static String message(String tag, Object wire) {
                        if (!(wire instanceof Map)) {
                            return "";
                        }
                        Map<?, ?> map = (Map<?, ?>) wire;
                        Object key = map.get("key");
                        if (!(key instanceof String) || ((String) key).length() == 0) {
                            return "";
                        }
                        Map<String, Object> args = new HashMap<String, Object>();
                        Object wireArgs = map.get("args");
                        if (wireArgs instanceof Map) {
                            for (Map.Entry<?, ?> entry : ((Map<?, ?>) wireArgs).entrySet()) {
                                args.put(String.valueOf(entry.getKey()), entry.getValue());
                            }
                        }
                        return format(tag, (String) key, args);
                    }

                    private static String argument(String tag, String type, Object value) {
                        if (value == null) {
                            return "";
                        }
                        if (value instanceof Map) {
                            return message(tag, value);
                        }
                        String text = String.valueOf(value);
                        if ("number".equals(type)) {
                            return numberText(tag, text);
                        }
                        if ("date".equals(type)) {
                            return dateText(tag, text);
                        }
                        if ("datetime".equals(type)) {
                            return dateTimeText(tag, text);
                        }
                        return text;
                    }

                    /**
                     * The CLDR plural category ({@code one}, {@code many}, {@code other}...) of a plain decimal in the language of
                     * {@code tag}; {@code other} for anything else.
                     */
                    public static String pluralCategory(String tag, String value) {
                        String plain = plainNumber(value.startsWith("-") ? value.substring(1) : value);
                        int dot = plain.indexOf('.');
                        String whole = dot < 0 ? plain : plain.substring(0, dot);
                        String fraction = dot < 0 ? "" : plain.substring(dot + 1);
                        if (!digits(whole, 0, whole.length()) || dot >= 0 && !digits(fraction, 0, fraction.length())
                                || whole.length() > 18) {
                            return "other";
                        }
                        long i = Long.parseLong(whole);
                        int v = fraction.length();
                        double n = Double.parseDouble(plain);
                        return category(language(tag), i, v, n);
                    }

                    /**
                     * A plain decimal ({@code -1234.5}) with the separators of the language of {@code tag} ({@code -1,234.5},
                     * {@code -1.234,5}), its decimals as they are; anything else as it is.
                     */
                    public static String numberText(String tag, String value) {
                        int start = value.startsWith("-") ? 1 : 0;
                        int dot = value.indexOf('.');
                        int end = dot < 0 ? value.length() : dot;
                        if (!digits(value, start, end) || dot >= 0 && !digits(value, dot + 1, value.length())) {
                            return value;
                        }
                        String group = text(tag, FORMAT_GROUP_SEPARATOR);
                        StringBuilder out = new StringBuilder(value.length() + 8);
                        if (start > 0) {
                            out.append('-');
                        }
                        for (int i = start; i < end; i++) {
                            if (i > start && (end - i) % 3 == 0) {
                                out.append(group);
                            }
                            out.append(value.charAt(i));
                        }
                        if (dot >= 0) {
                            out.append(text(tag, FORMAT_DECIMAL_SEPARATOR)).append(value.substring(dot + 1));
                        }
                        return out.toString();
                    }

                    /** An ISO local date ({@code 2026-12-18}) with the {@code format.date} of the language of {@code tag}; anything else as it is. */
                    public static String dateText(String tag, String value) {
                        int[] date = isoDate(value);
                        if (date == null || value.length() != 10) {
                            return value;
                        }
                        return pattern(text(tag, FORMAT_DATE), date[0], date[1], date[2], 0, 0, 0);
                    }

                    /**
                     * An ISO instant ({@code 2026-12-18T13:40:00Z}, or with an offset such as {@code -03:00}) with the
                     * {@code format.dateTime} of the language of {@code tag}, in the default time zone (the device's, the
                     * browser's under TeaVM, the server's on the JVM); anything else as it is.
                     */
                    public static String dateTimeText(String tag, String value) {
                        long millis = isoInstant(value);
                        if (millis == Long.MIN_VALUE) {
                            return value;
                        }
                        java.util.Calendar local = java.util.Calendar.getInstance();
                        local.setTime(new java.util.Date(millis));
                        return pattern(text(tag, FORMAT_DATE_TIME), local.get(java.util.Calendar.YEAR),
                                local.get(java.util.Calendar.MONTH) + 1, local.get(java.util.Calendar.DAY_OF_MONTH),
                                local.get(java.util.Calendar.HOUR_OF_DAY), local.get(java.util.Calendar.MINUTE),
                                local.get(java.util.Calendar.SECOND));
                    }

                    /**
                     * Formats with a pattern of the catalog: {@code yyyy}/{@code yy} year, {@code MM}/{@code M} month,
                     * {@code dd}/{@code d} day, {@code HH}/{@code H} hour of the day, {@code hh}/{@code h} hour on the 12-hour
                     * clock, {@code mm}/{@code m} minute, {@code ss}/{@code s} second, {@code a} AM/PM; any other character as it is.
                     */
                    public static String pattern(String pattern, int year, int month, int day, int hour, int minute, int second) {
                        StringBuilder out = new StringBuilder(pattern.length() + 8);
                        int i = 0;
                        while (i < pattern.length()) {
                            char c = pattern.charAt(i);
                            int run = 1;
                            while (i + run < pattern.length() && pattern.charAt(i + run) == c) {
                                run++;
                            }
                            switch (c) {
                            case 'y':
                                out.append(run == 2 ? pad(year % 100, 2) : pad(year, run));
                                break;
                            case 'M':
                                out.append(pad(month, run));
                                break;
                            case 'd':
                                out.append(pad(day, run));
                                break;
                            case 'H':
                                out.append(pad(hour, run));
                                break;
                            case 'h':
                                out.append(pad(hour % 12 == 0 ? 12 : hour % 12, run));
                                break;
                            case 'm':
                                out.append(pad(minute, run));
                                break;
                            case 's':
                                out.append(pad(second, run));
                                break;
                            case 'a':
                                out.append(hour < 12 ? "AM" : "PM");
                                break;
                            default:
                                out.append(pattern.substring(i, i + run));
                                break;
                            }
                            i += run;
                        }
                        return out.toString();
                    }

                    private static String pad(int value, int width) {
                        String text = Integer.toString(value);
                        StringBuilder out = new StringBuilder(width);
                        for (int n = text.length(); n < width; n++) {
                            out.append('0');
                        }
                        return out.append(text).toString();
                    }

                    private static boolean digits(String value, int from, int to) {
                        if (from >= to) {
                            return false;
                        }
                        for (int i = from; i < to; i++) {
                            char c = value.charAt(i);
                            if (c < '0' || c > '9') {
                                return false;
                            }
                        }
                        return true;
                    }

                    private static int number(String value, int from, int to) {
                        return digits(value, from, to) ? Integer.parseInt(value.substring(from, to)) : -1;
                    }

                    /** Year, month and day of the {@code yyyy-MM-dd} the value starts with; {@code null} when it does not. */
                    private static int[] isoDate(String value) {
                        if (value.length() < 10 || value.charAt(4) != '-' || value.charAt(7) != '-') {
                            return null;
                        }
                        int year = number(value, 0, 4);
                        int month = number(value, 5, 7);
                        int day = number(value, 8, 10);
                        if (year < 0 || month < 1 || month > 12 || day < 1 || day > daysIn(year, month)) {
                            return null;
                        }
                        return new int[] { year, month, day };
                    }

                    private static int daysIn(int year, int month) {
                        if (month == 2) {
                            return year % 4 == 0 && (year % 100 != 0 || year % 400 == 0) ? 29 : 28;
                        }
                        return month == 4 || month == 6 || month == 9 || month == 11 ? 30 : 31;
                    }

                    /**
                     * The epoch milliseconds of {@code yyyy-MM-ddTHH:mm[:ss[.fraction]]} followed by {@code Z} or an offset
                     * {@code ±HH:mm}; {@link Long#MIN_VALUE} when the value is not one.
                     */
                    private static long isoInstant(String value) {
                        int[] date = isoDate(value);
                        if (date == null || value.length() < 17 || value.charAt(10) != 'T' || value.charAt(13) != ':') {
                            return Long.MIN_VALUE;
                        }
                        int hour = number(value, 11, 13);
                        int minute = number(value, 14, 16);
                        int second = 0;
                        int millis = 0;
                        int i = 16;
                        if (value.charAt(i) == ':') {
                            second = number(value, i + 1, Math.min(i + 3, value.length()));
                            i += 3;
                            if (i < value.length() && value.charAt(i) == '.') {
                                int from = ++i;
                                while (i < value.length() && value.charAt(i) >= '0' && value.charAt(i) <= '9') {
                                    i++;
                                }
                                if (i == from) {
                                    return Long.MIN_VALUE;
                                }
                                String fraction = (value.substring(from, i) + "00").substring(0, 3);
                                millis = Integer.parseInt(fraction);
                            }
                        }
                        if (hour < 0 || hour > 23 || minute < 0 || minute > 59 || second < 0 || second > 59 || i >= value.length()) {
                            return Long.MIN_VALUE;
                        }
                        int offset;
                        char zone = value.charAt(i);
                        if (zone == 'Z' && i + 1 == value.length()) {
                            offset = 0;
                        } else if ((zone == '+' || zone == '-') && i + 6 == value.length() && value.charAt(i + 3) == ':') {
                            int hours = number(value, i + 1, i + 3);
                            int minutes = number(value, i + 4, i + 6);
                            if (hours < 0 || hours > 18 || minutes < 0 || minutes > 59) {
                                return Long.MIN_VALUE;
                            }
                            offset = (zone == '-' ? -1 : 1) * (hours * 60 + minutes);
                        } else {
                            return Long.MIN_VALUE;
                        }
                        long days = epochDay(date[0], date[1], date[2]);
                        return ((days * 24 + hour) * 60 + minute - offset) * 60000L + second * 1000L + millis;
                    }

                    /** Days from 1970-01-01 to a date of the proleptic Gregorian calendar. */
                    private static long epochDay(int year, int month, int day) {
                        int y = month <= 2 ? year - 1 : year;
                        int era = (y >= 0 ? y : y - 399) / 400;
                        int yearOfEra = y - era * 400;
                        int dayOfYear = (153 * (month + (month > 2 ? -3 : 9)) + 2) / 5 + day - 1;
                        int dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear;
                        return era * 146097L + dayOfEra - 719468;
                    }
                """);
        sb.append("\n    private static String category(String language, long i, int v, double n) {\n");
        for (var language : catalog.keySet()) {
            sb.append("        if (").append(javaString(language)).append(".equals(language)) {\n");
            for (var rule : PluralRules.of(language)) {
                sb.append("            if (").append(rule.condition()).append(") {\n                return ")
                        .append(javaString(rule.category())).append(";\n            }\n");
            }
            sb.append("            return \"other\";\n        }\n");
        }
        sb.append("        return \"other\";\n    }\n}\n");
        return sb.toString();
    }

    /**
     * {@code own(language, key)}, the text of a key of this catalog, and the classes it reads: one per language and block
     * of keys, a block chosen by the key's hash, each loaded the first time a key of it is asked in its language. No
     * method or class grows past what the JVM takes, whatever the catalog's size.
     */
    private static void blocks(StringBuilder sb, Map<String, Map<String, String>> catalog) {
        var languages = new ArrayList<>(catalog.keySet());
        var count = Math.max(1, (catalog.get(languages.get(0)).size() + BLOCK_KEYS - 1) / BLOCK_KEYS);
        sb.append("\n    private static final int BLOCKS = ").append(count).append(";\n");
        sb.append("\n    /** The text of {@code key} in {@code language} in this catalog; {@code null} when it has none. */\n");
        sb.append("    private static String own(String language, String key) {\n");
        sb.append("        int block = (key.hashCode() & 0x7fffffff) % BLOCKS;\n");
        for (int l = 0; l < languages.size(); l++) {
            sb.append("        if (").append(javaString(languages.get(l))).append(".equals(language)) {\n");
            sb.append("            switch (block) {\n");
            for (int b = 0; b < count; b++) {
                sb.append("            case ").append(b).append(":\n                return ").append(blockClass(languages.get(l), b))
                        .append(".text(key);\n");
            }
            sb.append("            default:\n                return null;\n            }\n        }\n");
        }
        sb.append("        return null;\n    }\n");
        for (var language : languages) {
            var byBlock = new ArrayList<List<Map.Entry<String, String>>>();
            for (int b = 0; b < count; b++) {
                byBlock.add(new ArrayList<>());
            }
            for (var entry : catalog.get(language).entrySet()) {
                byBlock.get((entry.getKey().hashCode() & 0x7fffffff) % count).add(entry);
            }
            for (int b = 0; b < count; b++) {
                sb.append("\n    private static final class ").append(blockClass(language, b)).append(" {\n\n");
                sb.append("        static String text(String key) {\n            switch (key) {\n");
                for (var entry : byBlock.get(b)) {
                    sb.append("            case ").append(javaString(entry.getKey())).append(":\n                return ")
                            .append(javaString(entry.getValue())).append(";\n");
                }
                sb.append("            default:\n                return null;\n            }\n        }\n    }\n");
            }
        }
    }

    /**
     * The enum of the catalog's languages, the default first: a constant per tag ({@code pt-BR} → {@code PT_BR}), its
     * {@code tag()}, {@code DEFAULT}, {@code of(tag)} (exact) and {@code match(tag)} (as {@code language(tag)} chooses).
     */
    private static void languageEnum(StringBuilder sb, Collection<String> languages) {
        sb.append("""
                    /**
                     * The languages of the catalog, the default first, each with its tag. A text travels and is formatted by the
                     * tag ({@code format(tag, ...)}); the code compares the constants.
                     */
                    public enum Language {
                """);
        var list = new ArrayList<>(languages);
        for (int i = 0; i < list.size(); i++) {
            sb.append("        ").append(languageConstant(list.get(i))).append("(").append(javaString(list.get(i)))
                    .append(i == list.size() - 1 ? ");\n" : "),\n");
        }
        sb.append("\n        /** The default language. */\n        public static final Language DEFAULT = ")
                .append(languageConstant(list.get(0))).append(";\n");
        sb.append("""

                        private final String tag;

                        Language(String tag) {
                            this.tag = tag;
                        }

                        /** As the catalog writes it: {@code pt-BR}. */
                        public String tag() {
                            return tag;
                        }

                        /** The language whose tag is {@code tag}, as the catalog writes it; {@code null} for one it does not have. */
                        public static Language of(String tag) {
                            for (Language language : values()) {
                                if (language.tag.equals(tag)) {
                                    return language;
                                }
                            }
                            return null;
                        }

                        /** The catalog's language for any tag ({@code pt} finds {@code pt-BR}), as {@code language(tag)} chooses it. */
                        public static Language match(String tag) {
                            return of(language(tag));
                        }
                    }

                """);
    }

    /** A language's constant: {@code pt-BR} → {@code PT_BR}, {@code es-419} → {@code ES_419}. */
    static String languageConstant(String tag) {
        var name = tag.toUpperCase(Locale.ROOT)
                .replace('-', '_');
        if (!name.matches("[A-Z][A-Z0-9_]*")) {
            throw new IllegalStateException("The language " + tag + " makes no constant: a tag is letters, digits and -");
        }
        return name;
    }

    /** {@code pt-BR}, block 3 → {@code PtBr3}. */
    private static String blockClass(String language, int block) {
        var sb = new StringBuilder();
        for (var part : language.split("-")) {
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1).toLowerCase());
        }
        return sb.append(block).toString();
    }

    /** The Java texts of a module's catalog: its key constants, its texts, and its {@code CATALOG}. */
    private String moduleTexts(String pkg, Map<String, Map<String, String>> catalog) {
        var root = config.rootTexts();
        var rootSimple = root.substring(root.lastIndexOf('.') + 1);
        var sb = new StringBuilder();
        sb.append("// @formatter:off\n// ").append(notice).append("\npackage ").append(pkg).append(";\n\n");
        if (!root.substring(0, Math.max(0, root.lastIndexOf('.'))).equals(pkg)) {
            sb.append("import ").append(root).append(";\n\n");
        }
        sb.append("/**\n * The UI texts of ").append(config.name()).append(", a module of the application under {@code ")
                .append(config.namespace()).append("}: their keys, and\n");
        sb.append(" * the texts of each language, which {@link ").append(rootSimple)
                .append("} finds once {@link #CATALOG} is added to it at start.\n */\n");
        sb.append("public final class ").append(config.textsClass()).append(" {\n\n");
        sb.append("    /** The first word of every key. */\n    public static final String NAMESPACE = ")
                .append(javaString(config.namespace())).append(";\n\n");
        sb.append("    /** The languages of the catalog, the default first. */\n    public static final String[] LANGUAGES = { ");
        sb.append(String.join(", ", catalog.keySet().stream().map(GenerateMessages::javaString).toList())).append(" };\n\n");
        for (var key : catalog.get(defaultLanguage).keySet()) {
            sb.append("    public static final String ").append(constant(key)).append(" = ").append(javaString(key))
                    .append(";\n");
        }
        sb.append("\n    /** What {@link ").append(rootSimple).append("#add} takes. */\n");
        sb.append("    public static final ").append(rootSimple).append(".Catalog CATALOG = new ").append(rootSimple)
                .append(".Catalog() {\n\n");
        sb.append("        public String namespace() {\n            return NAMESPACE;\n        }\n\n");
        sb.append("        public String[] languages() {\n            return LANGUAGES.clone();\n        }\n\n");
        sb.append("        public String text(String language, String key) {\n            return own(language, key);\n        }\n");
        sb.append("    };\n\n");
        sb.append("    private ").append(config.textsClass()).append("() {\n    }\n");
        blocks(sb, catalog);
        sb.append("}\n");
        return sb.toString();
    }

    private String factories(Map<String, Map<String, String>> catalog) {
        var reference = catalog.get(defaultLanguage);
        var sb = new StringBuilder();
        sb.append("// @formatter:off\n// ").append(notice).append("\npackage ").append(config.javaFactoriesPackage()).append(";\n\n");
        if (config.messageClass() != null) {
            sb.append("import ").append(config.messageClass()).append(";\n\n");
        }
        sb.append("/**\n * One {@link Message} per key of the catalog ({@link ").append(config.textsClass())
                .append("}), with a parameter per placeholder, typed by\n");
        sb.append(" * it: a text is any {@code Object}, a number a {@link Number}, a date a {@link java.time.LocalDate}, a\n");
        sb.append(" * date-time a {@link java.time.Instant}, a message a {@link Message}, a plural a {@link Number}, a select a\n");
        sb.append(" * {@code String}. A message that lacks an argument, or gives one of another type, does not compile.\n */\n");
        sb.append("public final class ").append(config.factoriesClass()).append(" {\n\n    private ")
                .append(config.factoriesClass()).append("() {\n    }\n");
        for (var entry : reference.entrySet()) {
            var names = placeholders(entry.getValue());
            sb.append("\n    /** ").append(javadoc(entry.getValue())).append(" */\n");
            sb.append("    public static Message ").append(method(entry.getKey())).append("(");
            sb.append(String.join(", ", names.entrySet().stream().map(n -> javaType(n.getValue()) + " " + n.getKey()).toList()))
                    .append(") {\n");
            sb.append("        return Message.of(").append(config.textsClass()).append(".").append(constant(entry.getKey()));
            for (var name : names.entrySet()) {
                sb.append(", ").append(javaString(name.getKey())).append(", ").append(javaArgument(name.getValue(), name.getKey()));
            }
            sb.append(");\n    }\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    private static String javaType(String type) {
        return switch (type) {
        case "number" -> "Number";
        case "date" -> "java.time.LocalDate";
        case "datetime" -> "java.time.Instant";
        case "message" -> "Message";
        case "plural" -> "Number";
        case "select" -> "String";
        default -> "Object";
        };
    }

    /** The factory's expression of an argument: a number, a date or a date-time as the string it travels as. */
    private static String javaArgument(String type, String name) {
        return switch (type) {
        case "number", "plural" -> "Message.number(" + name + ")";
        case "date" -> "Message.date(" + name + ")";
        case "datetime" -> "Message.dateTime(" + name + ")";
        default -> name;
        };
    }

    // :: TypeScript

    /**
     * The TypeScript: the keys, the default language's texts and the formatting in the configured file, and each other
     * language's texts in a file of its own next to it ({@code messages.pt-BR.ts}), loaded when the client asks for it.
     */
    private Map<Path, String> typescript(Map<String, Map<String, String>> catalog) {
        var out = new LinkedHashMap<Path, String>();
        var file = config.typeScript();
        var stem = file.getFileName().toString().replaceFirst("\\.ts$", "");
        var sb = new StringBuilder();
        sb.append("// ").append(notice).append("\n/* eslint-disable */\n\n");
        sb.append("/** The languages of the catalog, the default first, each by its tag. */\nexport const Language = {\n");
        for (var language : catalog.keySet()) {
            sb.append("  ").append(languageConstant(language)).append(": ").append(jsString(language)).append(",\n");
        }
        sb.append("} as const\n\nexport type Language = (typeof Language)[keyof typeof Language]\n\n");
        sb.append("/** The languages of the catalog, the default first. */\n");
        sb.append("export const LANGUAGES: readonly Language[] = Object.values(Language)\n\n");
        sb.append("export const DEFAULT_LANGUAGE: Language = Language.").append(languageConstant(defaultLanguage)).append("\n\n");
        sb.append("export type MessageKey =\n");
        var keys = new ArrayList<>(catalog.get(defaultLanguage).keySet());
        for (int i = 0; i < keys.size(); i++) {
            sb.append("  | ").append(jsString(keys.get(i))).append(i == keys.size() - 1 ? "\n\n" : "\n");
        }
        sb.append("/** A text to show, as it travels from the presentation: a key and the values of its placeholders. */\n");
        sb.append("export interface Message {\n  key: string\n  args?: Record<string, MessageArg>\n}\n\n");
        sb.append("/** The value of a placeholder: a number, a date or a date-time travels as a string; a message as a message. */\n");
        sb.append("export type MessageArg = string | Message | null | undefined\n\n");
        sb.append("const TEXTS: Partial<Record<Language, Record<string, string>>> = {\n");
        sb.append("  ").append(jsString(defaultLanguage)).append(": {\n");
        for (var entry : catalog.get(defaultLanguage).entrySet()) {
            sb.append("    ").append(jsString(entry.getKey())).append(": ").append(jsString(entry.getValue())).append(",\n");
        }
        sb.append("  },\n}\n\n");
        sb.append("const LOADERS: Partial<Record<Language, () => Promise<{ default: Record<string, string> }>>> = {\n");
        for (var language : catalog.keySet()) {
            if (language.equals(defaultLanguage)) {
                continue;
            }
            var name = stem + "." + language;
            sb.append("  ").append(jsString(language)).append(": () => import(").append(jsString("./" + name)).append("),\n");
            var lang = new StringBuilder();
            lang.append("// ").append(notice).append("\n/* eslint-disable */\n\n");
            lang.append("/** The texts of ").append(language).append(", which the catalog's file loads when it is asked for. */\n");
            lang.append("const texts: Record<string, string> = {\n");
            for (var entry : catalog.get(language).entrySet()) {
                lang.append("  ").append(jsString(entry.getKey())).append(": ").append(jsString(entry.getValue())).append(",\n");
            }
            lang.append("}\n\nexport default texts\n");
            out.put(file.resolveSibling(name + ".ts"), lang.toString());
        }
        sb.append("}\n\n");
        sb.append("""
                /**
                 * Loads the texts of a language, once: until they come, its keys show in the default language. A client loads
                 * its language before it draws.
                 */
                export async function loadLanguage(language: Language): Promise<void> {
                  if (TEXTS[language]) return
                  const load = LOADERS[language]
                  if (load) TEXTS[language] = (await load()).default
                }

                /** Whether the texts of a language are here. */
                export function isLoaded(language: Language): boolean {
                  return TEXTS[language] !== undefined
                }

                /** Gives the texts of a language at once, as its file has them: for a test or a page that has them already. */
                export function addTexts(language: Language, texts: Record<string, string>): void {
                  TEXTS[language] = texts
                }

                """);
        sb.append("""
                /** The catalog's language for a tag: the exact one, else the first with the same language, else the default. */
                export function languageOf(tag: string | null | undefined): Language {
                  if (!tag) return DEFAULT_LANGUAGE
                  const normalized = tag.replace(/_/g, "-").toLowerCase()
                  const exact = LANGUAGES.find((l) => l.toLowerCase() === normalized)
                  if (exact) return exact
                  const base = normalized.split("-")[0]
                  return LANGUAGES.find((l) => l.toLowerCase().startsWith(base + "-")) ?? DEFAULT_LANGUAGE
                }

                /**
                 * The text of a key in a language, each placeholder replaced by its argument, formatted by the type it declares:
                 * `{name}` as it is, `{name,number}` a plain decimal with the language's separators, `{name,date}` an ISO local
                 * date with `format.date`, `{name,datetime}` an ISO instant with `format.dateTime` in the browser's time zone,
                 * `{name,message}` a message of its own in the same language. `{n, plural, =0 {…} one {…} other {…}}` shows the
                 * branch of the exact match, else of the number's plural category in the language (`Intl.PluralRules`), else
                 * `other`, its `#` the number; `{x, select, a {…} other {…}}` the branch of the value, else `other`. A value that
                 * does not read as its type shows as it is; a placeholder without an argument stays as it is.
                 */
                export function text(language: Language, key: MessageKey | string, args?: Record<string, MessageArg>): string {
                  const raw = rawText(language, key)
                  if (!args) return raw
                  return render(language, raw, args, undefined)
                }

                function render(language: Language, text: string, args: Record<string, MessageArg>, pound: string | undefined): string {
                  let out = ""
                  let i = 0
                  while (i < text.length) {
                    const c = text[i]
                    if (c === "#" && pound !== undefined) {
                      out += pound
                      i++
                      continue
                    }
                    const close = c === "{" ? closing(text, i) : -1
                    if (close > i) {
                      out += placeholder(language, text.substring(i + 1, close), args, pound) ?? text.substring(i, close + 1)
                      i = close + 1
                      continue
                    }
                    out += c
                    i++
                  }
                  return out
                }

                function closing(text: string, open: number): number {
                  let depth = 0
                  for (let i = open; i < text.length; i++) {
                    if (text[i] === "{") depth++
                    else if (text[i] === "}" && --depth === 0) return i
                  }
                  return -1
                }

                function placeholder(
                  language: Language,
                  inner: string,
                  args: Record<string, MessageArg>,
                  pound: string | undefined,
                ): string | undefined {
                  const comma = inner.indexOf(",")
                  const name = (comma < 0 ? inner : inner.substring(0, comma)).trim()
                  if (!(name in args)) return undefined
                  const value = args[name]
                  if (comma < 0) return argument(language, undefined, value)
                  const rest = inner.substring(comma + 1)
                  const second = rest.indexOf(",")
                  const type = (second < 0 ? rest : rest.substring(0, second)).trim()
                  if (second < 0 || (type !== "plural" && type !== "select")) return argument(language, type, value)
                  const branches = branchesOf(rest.substring(second + 1))
                  const plain = value === null || value === undefined ? "" : String(value)
                  if (type === "select") return render(language, branches[plain] ?? branches["other"] ?? "", args, pound)
                  const branch = branches["=" + plainNumber(plain)] ?? branches[pluralCategory(language, plain)] ?? branches["other"]
                  return render(language, branch ?? "", args, numberText(language, plain))
                }

                function branchesOf(spec: string): Record<string, string> {
                  const out: Record<string, string> = {}
                  let i = 0
                  while (i < spec.length) {
                    while (i < spec.length && /\\s/.test(spec[i])) i++
                    const start = i
                    while (i < spec.length && spec[i] !== "{" && !/\\s/.test(spec[i])) i++
                    const selector = spec.substring(start, i)
                    while (i < spec.length && /\\s/.test(spec[i])) i++
                    const close = spec[i] === "{" ? closing(spec, i) : -1
                    if (close < 0) break
                    out[selector] = spec.substring(i + 1, close)
                    i = close + 1
                  }
                  return out
                }

                /** A plain decimal without the zeros that end its fraction (`1.50` → `1.5`, `2.0` → `2`). */
                function plainNumber(value: string): string {
                  return value.includes(".") ? value.replace(/\\.?0+$/, "") : value
                }

                const PLURAL_RULES: Partial<Record<Language, Intl.PluralRules>> = {}

                /** The CLDR plural category (`one`, `many`, `other`…) of a plain decimal in a language; `other` for anything else. */
                export function pluralCategory(language: Language, value: string): string {
                  if (!/^-?\\d+(?:\\.\\d+)?$/.test(value)) return "other"
                  const rules = (PLURAL_RULES[language] ??= new Intl.PluralRules(language))
                  return rules.select(Math.abs(Number(value)))
                }

                /** The text of a message from the presentation, in a language. */
                export function translate(language: Language, message: Message | null | undefined): string {
                  return message && typeof message.key === "string" && message.key ? text(language, message.key, message.args) : ""
                }

                function rawText(language: Language, key: string): string {
                  return TEXTS[language]?.[key] ?? TEXTS[DEFAULT_LANGUAGE]?.[key] ?? key
                }

                function argument(language: Language, type: string | undefined, value: MessageArg): string {
                  if (value === null || value === undefined) return ""
                  if (typeof value === "object") return translate(language, value)
                  const plain = String(value)
                  switch (type) {
                    case "number":
                      return numberText(language, plain)
                    case "date":
                      return dateText(language, plain)
                    case "datetime":
                      return dateTimeText(language, plain)
                    default:
                      return plain
                  }
                }

                /** A plain decimal (`-1234.5`) with the language's separators (`-1,234.5`, `-1.234,5`); anything else as it is. */
                export function numberText(language: Language, value: string): string {
                  const match = /^(-?)(\\d+)(?:\\.(\\d+))?$/.exec(value)
                  if (!match) return value
                  const whole = match[2].replace(/\\B(?=(\\d{3})+$)/g, rawText(language, "format.groupSeparator"))
                  const fraction = match[3] === undefined ? "" : rawText(language, "format.decimalSeparator") + match[3]
                  return match[1] + whole + fraction
                }

                /** An ISO local date (`2026-12-18`) with the language's `format.date`; anything else as it is. */
                export function dateText(language: Language, value: string): string {
                  const match = /^(\\d{4})-(\\d{2})-(\\d{2})$/.exec(value)
                  if (!match) return value
                  const [year, month, day] = [Number(match[1]), Number(match[2]), Number(match[3])]
                  const date = new Date(2000, month - 1, day)
                  date.setFullYear(year)
                  if (date.getFullYear() !== year || date.getMonth() !== month - 1 || date.getDate() !== day) return value
                  return pattern(rawText(language, "format.date"), date)
                }

                /**
                 * An ISO instant (`2026-12-18T13:40:00Z`, or with an offset such as `-03:00`) with the language's
                 * `format.dateTime`, in the browser's time zone; anything else as it is.
                 */
                export function dateTimeText(language: Language, value: string): string {
                  if (!/^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(?::\\d{2}(?:\\.\\d+)?)?(?:Z|[+-]\\d{2}:\\d{2})$/.test(value)) return value
                  const date = new Date(value)
                  return isNaN(date.getTime()) ? value : pattern(rawText(language, "format.dateTime"), date)
                }

                /**
                 * Formats the local fields of a date with a pattern of the catalog: `yyyy`/`yy` year, `MM`/`M` month, `dd`/`d`
                 * day, `HH`/`H` hour of the day, `hh`/`h` hour on the 12-hour clock, `mm`/`m` minute, `ss`/`s` second, `a`
                 * AM/PM; any other character as it is.
                 */
                function pattern(format: string, date: Date): string {
                  const hour = date.getHours()
                  return format.replace(/(.)\\1*/g, (run) => {
                    const pad = (value: number) => String(value).padStart(run.length, "0")
                    switch (run[0]) {
                      case "y":
                        return run.length === 2 ? pad(date.getFullYear() % 100) : pad(date.getFullYear())
                      case "M":
                        return pad(date.getMonth() + 1)
                      case "d":
                        return pad(date.getDate())
                      case "H":
                        return pad(hour)
                      case "h":
                        return pad(hour % 12 === 0 ? 12 : hour % 12)
                      case "m":
                        return pad(date.getMinutes())
                      case "s":
                        return pad(date.getSeconds())
                      case "a":
                        return hour < 12 ? "AM" : "PM"
                      default:
                        return run
                    }
                  })
                }
                """);
        out.put(file, sb.toString());
        return reorder(file, out);
    }

    // :: Dart

    /**
     * The Dart: the keys, the default language's texts and the formatting in the configured file, and each other
     * language's texts in a library of its own next to it ({@code messages_pt_br.dart}), imported deferred: loaded when
     * the client asks for it.
     */
    private Map<Path, String> dart(Map<String, Map<String, String>> catalog) {
        var out = new LinkedHashMap<Path, String>();
        var file = config.dart();
        var stem = file.getFileName().toString().replaceFirst("\\.dart$", "");
        var sb = new StringBuilder();
        sb.append("// ").append(notice).append("\n// ignore_for_file: lines_longer_than_80_chars\n\n");
        sb.append("import '").append(config.dartFormatImport()).append("' show formatDatePattern;\n");
        for (var language : catalog.keySet()) {
            if (!language.equals(defaultLanguage)) {
                sb.append("import '").append(dartLibrary(stem, language)).append("' deferred as ").append(dartPrefix(language))
                        .append(";\n");
            }
        }
        sb.append("\n");
        sb.append("/// The languages of the catalog, the default first.\nconst List<String> languages = [")
                .append(String.join(", ", catalog.keySet().stream().map(GenerateMessages::dartString).toList())).append("];\n\n");
        sb.append("const String defaultLanguage = ").append(dartString(defaultLanguage)).append(";\n\n");
        sb.append("/// The languages of the catalog, the default first, each with its tag.\nenum Language {\n");
        var tags = new ArrayList<>(catalog.keySet());
        for (int i = 0; i < tags.size(); i++) {
            sb.append("  ").append(GenerateViewContract.dartConstant(languageConstant(tags.get(i)))).append("(")
                    .append(dartString(tags.get(i))).append(i == tags.size() - 1 ? ");\n" : "),\n");
        }
        sb.append("""

                  const Language(this.tag);

                  /// As the catalog writes it: `pt-BR`.
                  final String tag;

                  /// The language whose tag is [tag]; `null` for one the catalog does not have.
                  static Language? of(String? tag) {
                    for (final language in values) {
                      if (language.tag == tag) {
                        return language;
                      }
                    }
                    return null;
                  }

                  /// The catalog's language for any tag (`pt` finds `pt-BR`), as [languageOf] chooses it.
                  static Language match(String? tag) => of(languageOf(tag))!;
                }

                """);
        sb.append("/// The keys of the catalog.\nabstract final class MessageKeys {\n");
        for (var key : catalog.get(defaultLanguage).keySet()) {
            sb.append("  static const String ").append(method(key)).append(" = ").append(dartString(key)).append(";\n");
        }
        sb.append("}\n\nfinal Map<String, Map<String, String>> _texts = {\n");
        sb.append("  ").append(dartString(defaultLanguage)).append(": const {\n");
        for (var entry : catalog.get(defaultLanguage).entrySet()) {
            sb.append("    ").append(dartString(entry.getKey())).append(": ").append(dartString(entry.getValue())).append(",\n");
        }
        sb.append("  },\n};\n\n");
        sb.append("/// Loads the texts of a language, once: until they come, its keys show in the default language. A client\n");
        sb.append("/// loads its language before it draws.\nFuture<void> loadLanguage(String language) async {\n");
        sb.append("  if (_texts.containsKey(language)) return;\n  switch (language) {\n");
        for (var language : catalog.keySet()) {
            if (language.equals(defaultLanguage)) {
                continue;
            }
            var prefix = dartPrefix(language);
            sb.append("    case ").append(dartString(language)).append(":\n      await ").append(prefix)
                    .append(".loadLibrary();\n      _texts[language] = ").append(prefix).append(".texts;\n");
            var lib = new StringBuilder();
            lib.append("// ").append(notice).append("\n// ignore_for_file: lines_longer_than_80_chars\n\n");
            lib.append("/// The texts of ").append(language).append(", which the catalog's library loads when it is asked for.\n");
            lib.append("const Map<String, String> texts = {\n");
            for (var entry : catalog.get(language).entrySet()) {
                lib.append("  ").append(dartString(entry.getKey())).append(": ").append(dartString(entry.getValue())).append(",\n");
            }
            lib.append("};\n");
            out.put(file.resolveSibling(dartLibrary(stem, language)), lib.toString());
        }
        sb.append("  }\n}\n\n/// Whether the texts of a language are here.\nbool isLoaded(String language) => _texts.containsKey(language);\n\n");
        sb.append("""
                /// The catalog's language for a tag: the exact one, else the first with the same language, else the default.
                String languageOf(String? tag) {
                  if (tag == null || tag.isEmpty) return defaultLanguage;
                  final normalized = tag.replaceAll('_', '-').toLowerCase();
                  for (final l in languages) {
                    if (l.toLowerCase() == normalized) return l;
                  }
                  final base = normalized.split('-').first;
                  for (final l in languages) {
                    if (l.toLowerCase().startsWith('$base-')) return l;
                  }
                  return defaultLanguage;
                }

                /// The text of a key in a language, each placeholder replaced by its argument, formatted by the type it
                /// declares: `{name}` as it is, `{name,number}` a plain decimal with the language's separators, `{name,date}`
                /// an ISO local date with `format.date`, `{name,datetime}` an ISO instant with `format.dateTime` in the
                /// device's time zone, `{name,message}` a message of its own (`{"key", "args"}`) in the same language.
                /// `{n, plural, =0 {…} one {…} other {…}}` shows the branch of the exact match, else of the number's plural
                /// category in the language, else `other`, its `#` the number; `{x, select, a {…} other {…}}` the branch of
                /// the value, else `other`. A `null` shows as nothing, a value that does not read as its type as it is; a
                /// placeholder without an argument stays as it is.
                String text(String language, String key, [Map<String, Object?>? args]) {
                  final raw = _raw(language, key);
                  if (args == null || args.isEmpty) return raw;
                  return _render(language, raw, args, null);
                }

                String _render(String language, String text, Map<String, Object?> args, String? pound) {
                  final out = StringBuffer();
                  var i = 0;
                  while (i < text.length) {
                    final c = text[i];
                    if (c == '#' && pound != null) {
                      out.write(pound);
                      i++;
                      continue;
                    }
                    final close = c == '{' ? _closing(text, i) : -1;
                    if (close > i) {
                      out.write(_placeholder(language, text.substring(i + 1, close), args, pound) ?? text.substring(i, close + 1));
                      i = close + 1;
                      continue;
                    }
                    out.write(c);
                    i++;
                  }
                  return out.toString();
                }

                int _closing(String text, int open) {
                  var depth = 0;
                  for (var i = open; i < text.length; i++) {
                    if (text[i] == '{') {
                      depth++;
                    } else if (text[i] == '}' && --depth == 0) {
                      return i;
                    }
                  }
                  return -1;
                }

                String? _placeholder(String language, String inner, Map<String, Object?> args, String? pound) {
                  final comma = inner.indexOf(',');
                  final name = (comma < 0 ? inner : inner.substring(0, comma)).trim();
                  if (!args.containsKey(name)) return null;
                  final value = args[name];
                  if (comma < 0) return _argument(language, null, value);
                  final rest = inner.substring(comma + 1);
                  final second = rest.indexOf(',');
                  final type = (second < 0 ? rest : rest.substring(0, second)).trim();
                  if (second < 0 || (type != 'plural' && type != 'select')) return _argument(language, type, value);
                  final branches = _branches(rest.substring(second + 1));
                  final plain = value == null ? '' : '$value';
                  if (type == 'select') return _render(language, branches[plain] ?? branches['other'] ?? '', args, pound);
                  final branch = branches['=${_plainNumber(plain)}'] ?? branches[pluralCategory(language, plain)] ?? branches['other'];
                  return _render(language, branch ?? '', args, numberText(language, plain));
                }

                final RegExp _space = RegExp(r'\\s');

                Map<String, String> _branches(String spec) {
                  final out = <String, String>{};
                  var i = 0;
                  while (i < spec.length) {
                    while (i < spec.length && _space.hasMatch(spec[i])) {
                      i++;
                    }
                    final start = i;
                    while (i < spec.length && spec[i] != '{' && !_space.hasMatch(spec[i])) {
                      i++;
                    }
                    final selector = spec.substring(start, i);
                    while (i < spec.length && _space.hasMatch(spec[i])) {
                      i++;
                    }
                    final close = i < spec.length && spec[i] == '{' ? _closing(spec, i) : -1;
                    if (close < 0) break;
                    out[selector] = spec.substring(i + 1, close);
                    i = close + 1;
                  }
                  return out;
                }

                /// A plain decimal without the zeros that end its fraction (`1.50` → `1.5`, `2.0` → `2`).
                String _plainNumber(String value) => value.contains('.') ? value.replaceFirst(RegExp(r'\\.?0+$'), '') : value;

                final RegExp _plain = RegExp(r'^(\\d+)(?:\\.(\\d+))?$');

                /// The CLDR plural category (`one`, `many`, `other`…) of a plain decimal in a language; `other` for anything else.
                String pluralCategory(String language, String value) {
                  final plain = _plainNumber(value.startsWith('-') ? value.substring(1) : value);
                  final match = _plain.firstMatch(plain);
                  final whole = match?.group(1);
                  if (match == null || whole == null || whole.length > 18) return 'other';
                  final i = int.parse(whole);
                  final v = match.group(2)?.length ?? 0;
                  final n = double.parse(plain);
                  return _category(languageOf(language), i, v, n);
                }

                /// The text of a message from the presentation (`{"key", "args"}` as it travels), in a language.
                String translate(String language, Object? message) {
                  if (message is! Map) return message is String ? message : '';
                  final key = message['key'];
                  if (key is! String) return '';
                  final rawArgs = message['args'];
                  final args = rawArgs is Map ? rawArgs.map((k, v) => MapEntry('$k', v as Object?)) : null;
                  return text(language, key, args);
                }

                String _raw(String language, String key) => _texts[language]?[key] ?? _texts[defaultLanguage]?[key] ?? key;

                String _argument(String language, String? type, Object? value) {
                  if (value == null) return '';
                  if (value is Map) return translate(language, value);
                  final plain = '$value';
                  return switch (type) {
                    'number' => numberText(language, plain),
                    'date' => dateText(language, plain),
                    'datetime' => dateTimeText(language, plain),
                    _ => plain,
                  };
                }

                final RegExp _number = RegExp(r'^(-?)(\\d+)(?:\\.(\\d+))?$');
                final RegExp _date = RegExp(r'^(\\d{4})-(\\d{2})-(\\d{2})$');
                final RegExp _instant = RegExp(r'^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(?::\\d{2}(?:\\.\\d+)?)?(?:Z|[+-]\\d{2}:\\d{2})$');

                /// A plain decimal (`-1234.5`) with the language's separators (`-1,234.5`, `-1.234,5`); anything else as it is.
                String numberText(String language, String value) {
                  final match = _number.firstMatch(value);
                  if (match == null) return value;
                  final digits = match.group(2)!;
                  final out = StringBuffer(match.group(1)!);
                  final group = _raw(language, MessageKeys.formatGroupSeparator);
                  for (var i = 0; i < digits.length; i++) {
                    if (i > 0 && (digits.length - i) % 3 == 0) out.write(group);
                    out.write(digits[i]);
                  }
                  final fraction = match.group(3);
                  if (fraction != null) out.write('${_raw(language, MessageKeys.formatDecimalSeparator)}$fraction');
                  return out.toString();
                }

                /// An ISO local date (`2026-12-18`) with the language's `format.date`; anything else as it is.
                String dateText(String language, String value) {
                  final match = _date.firstMatch(value);
                  if (match == null) return value;
                  final year = int.parse(match.group(1)!);
                  final month = int.parse(match.group(2)!);
                  final day = int.parse(match.group(3)!);
                  final date = DateTime(year, month, day);
                  if (date.year != year || date.month != month || date.day != day) return value;
                  return formatDatePattern(date, _raw(language, MessageKeys.formatDate));
                }

                /// An ISO instant (`2026-12-18T13:40:00Z`, or with an offset such as `-03:00`) with the language's
                /// `format.dateTime`, in the device's time zone; anything else as it is.
                String dateTimeText(String language, String value) {
                  final instant = _instant.hasMatch(value) ? DateTime.tryParse(value) : null;
                  if (instant == null) return value;
                  return formatDatePattern(instant.toLocal(), _raw(language, MessageKeys.formatDateTime));
                }
                """);
        sb.append("\nString _category(String language, int i, int v, double n) {\n");
        for (var language : catalog.keySet()) {
            sb.append("  if (language == ").append(dartString(language)).append(") {\n");
            for (var rule : PluralRules.of(language)) {
                sb.append("    if (").append(rule.condition()).append(") return ").append(dartString(rule.category()))
                        .append(";\n");
            }
            sb.append("    return 'other';\n  }\n");
        }
        sb.append("  return 'other';\n}\n");
        out.put(file, sb.toString());
        return reorder(file, out);
    }

    // :: Helpers

    /** The catalog's file first, then its languages'. */
    private static Map<Path, String> reorder(Path file, Map<Path, String> files) {
        var out = new LinkedHashMap<Path, String>();
        out.put(file, files.get(file));
        files.forEach(out::putIfAbsent);
        return out;
    }

    /** {@code messages}, {@code pt-BR} → {@code messages_pt_br.dart}. */
    private static String dartLibrary(String stem, String language) {
        return stem + "_" + language.replace('-', '_').toLowerCase() + ".dart";
    }

    /** {@code pt-BR} → {@code pt_br}. */
    private static String dartPrefix(String language) {
        return language.replace('-', '_').toLowerCase();
    }

    /** {@code error.signin.tooMany} → {@code ERROR_SIGNIN_TOO_MANY}. */
    static String constant(String key) {
        return key.replace('.', '_').replaceAll("([a-z0-9])([A-Z])", "$1_$2").toUpperCase();
    }

    /** {@code error.signin.tooMany} → {@code errorSigninTooMany}. */
    static String method(String key) {
        var parts = key.split("\\.");
        var sb = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            sb.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
        }
        return sb.toString();
    }

    static String javaString(String s) {
        return CodeText.javaString(s);
    }

    static String jsString(String s) {
        return CodeText.jsString(s);
    }

    static String dartString(String s) {
        return CodeText.dartString(s);
    }

    private static String javadoc(String text) {
        return text.replace("*/", "*&#47;").replace("{", "&#123;").replace("}", "&#125;");
    }
}
