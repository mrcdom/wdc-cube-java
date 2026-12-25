package br.com.wdc.store.scripts.codegen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import br.com.wdc.framework.cube.AlertScope;
import br.com.wdc.framework.cube.ConfirmScope;
import br.com.wdc.framework.cube.DeclaredEvents;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.scripts.codegen.ViewContractModel.ListOf;
import br.com.wdc.store.scripts.codegen.ViewContractModel.MapOf;
import br.com.wdc.store.scripts.codegen.ViewContractModel.Scalar;
import br.com.wdc.store.scripts.codegen.ViewContractModel.Struct;
import br.com.wdc.store.scripts.codegen.ViewContractModel.StructRef;
import br.com.wdc.store.scripts.codegen.ViewContractModel.WireField;
import br.com.wdc.store.scripts.codegen.ViewContractModel.WireParam;
import br.com.wdc.store.scripts.codegen.ViewContractModel.WireType;

/**
 * Generates the remote views' contract for every client from the presentation's scopes: what each scope sends to the
 * client, typed, and how a view sends each of its events.
 *
 * <p>
 * For each scope with a {@code CLASS_ID} it writes:
 * </p>
 * <ul>
 * <li>the scope's state as the wire carries it ({@code ScopeSerializer}): each field with its type and its javadoc, a
 * scope it holds as {@code "<field>ViewId"}, a list of rows as {@code "<field>ViewIds"};</li>
 * <li>one sender per event, named after its field and typed by it ({@code EventOf<String>}), that sets the form data
 * the event reads — ciphered where the scope says so ({@code FormParam.ciphered}) — and submits its code: the code and
 * the names are written in it, and a view never names them;</li>
 * <li>its {@code CLASS_ID}, under which a view registers.</li>
 * </ul>
 * <p>
 * The structures those fields carry (records, classes with public fields) get a type of their own, with their javadoc.
 * </p>
 *
 * <p>
 * <b>One file per unit.</b> Each top-level scope class is a file, with the scopes nested in it ({@code CartScope}
 * holds {@code CartItemScope}); each structure is a file. A file sits at the path of its Java package, taken from the
 * application's package ({@code br.com.wdc.store.presentation.presenter.restricted.cart} →
 * {@code presenter/restricted/cart}; a class outside it, at its whole package), so two scopes of different screens may
 * share a simple name, and a view imports only what it draws:
 * </p>
 * <ul>
 * <li>React: {@code generated/contract/presenter/restricted/cart/CartScope.ts}, exporting {@code CartScope},
 * {@code CartScopeState} and the same for each nested scope;</li>
 * <li>Flutter: {@code lib/src/generated/contract/presenter/restricted/cart/cart_scope.dart}, with {@code wire.dart}
 * at the root;</li>
 * <li>TeaVM, SWT, Codename One, probe (Java 8 syntax):
 * {@code <client>.contract.presenter.restricted.cart.CartScopeContract}, a structure {@code ...ProductInfoContract},
 * and {@code <client>.contract.ViewContract} with the {@code EventSink} each client implements once over its
 * bridge.</li>
 * </ul>
 * <p>
 * The generated files are committed. The generator writes the files that changed and deletes, under each client's
 * contract folder, those no scope makes any more; {@code ViewContractTest} fails while a file is stale, missing or
 * left over.
 * </p>
 *
 * <p>
 * Run from the {@code fontes/} directory:
 * </p>
 *
 * <pre>
 * mvn exec:java -pl br.com.wdc.store/br.com.wdc.store.scripts \
 *     -Dexec.mainClass="br.com.wdc.store.scripts.codegen.GenerateViewContract"
 * </pre>
 */
public final class GenerateViewContract {

    static final String REMOTE = "br.com.wdc.store/br.com.wdc.store.view.remote/";

    /** Where the React contract goes, from {@code fontes/}: the generator owns the folder. */
    static final Path TS_ROOT = Path.of(REMOTE + "remote.shell.react/src/scripts/generated/contract");

    /** Where the Flutter contract goes, from {@code fontes/}: the generator owns the folder. */
    static final Path DART_ROOT = Path.of(REMOTE + "remote.shell.flutter/flutter.commons/lib/src/generated/contract");

    /** Each Java client: the package under which its contract goes, and its source folder. */
    static final Map<String, Path> JAVA = javaClients();

    /** Where the javadoc of the scopes and of what they carry is read, from {@code fontes/}. */
    static final List<Path> SOURCES = List.of(
            Path.of("br.com.wdc.store/br.com.wdc.store.presentation/src/main/java"),
            Path.of("br.com.wdc.store/br.com.wdc.store.i18n/src/main/java"),
            Path.of("br.com.wdc.framework/br.com.wdc.framework.cube/src/main/java"));

    private static final String GENERATED = "Generated by GenerateViewContract from the presentation's scopes: do not edit.";

    private static final String APP_PACKAGE = StoreApplication.class.getPackageName();

    /** What a client needs to know of one scope. */
    public record ScopeContract(Class<?> type, String classId, String doc, List<EventContract> events,
            List<WireField> state) {

        /** Its simple name. */
        public String name() {
            return type.getSimpleName();
        }

        /** What the clients call it: its simple name without the suffix {@code Scope} ({@code LoginScope} → {@code Login}). */
        public String base() {
            var name = name();
            return name.endsWith("Scope") && name.length() > "Scope".length()
                    ? name.substring(0, name.length() - "Scope".length())
                    : name;
        }

        /** Its state's type: {@code LoginState}. */
        public String stateName() {
            return base() + "State";
        }

        /** The emitter of its events, bound to one view, with the class id: {@code LoginEmitter}. */
        public String emitterName() {
            return base() + "Emitter";
        }
    }

    /**
     * One event: the field that holds it, its code, its doc, the values it sends, and whether the view fires it without
     * the user ({@code silent}: it goes without showing the page busy).
     */
    public record EventContract(String field, int code, String doc, List<WireParam> values, boolean silent) {

        /** The form data names it reads, in order. */
        public List<String> params() {
            return values.stream().map(WireParam::name).toList();
        }
    }

    /** The scopes and the structures they carry. */
    public record Contract(List<ScopeContract> scopes, List<Struct> structs) {

        /** The scopes by the top-level class whose file holds them: the top-level scope first, then those nested. */
        public Map<Class<?>, List<ScopeContract>> units() {
            var out = new TreeMap<Class<?>, List<ScopeContract>>(Comparator.comparing(Class::getName));
            for (var scope : scopes) {
                out.computeIfAbsent(topOf(scope.type()), top -> new ArrayList<>()).add(scope);
            }
            for (var unit : out.entrySet()) {
                unit.getValue().sort(Comparator.comparing((ScopeContract s) -> s.type() != unit.getKey())
                        .thenComparing(ScopeContract::name));
            }
            return out;
        }
    }

    /** Every generated file by its path from {@code fontes/}, and the folders the generator owns. */
    public record Output(Map<Path, String> files, List<Path> roots) {
    }

    private GenerateViewContract() {
    }

    public static void main(String[] args) {
        var fontes = Path.of(args.length > 0 ? args[0] : ".").toAbsolutePath().normalize();
        var output = render(fontes);
        int written = 0;
        int deleted = 0;
        for (var file : output.files().entrySet()) {
            var path = fontes.resolve(file.getKey());
            if (!file.getValue().equals(readOrNull(path))) {
                GenerateMessages.write(path, file.getValue());
                written++;
            }
        }
        for (var leftOver : leftOvers(fontes, output)) {
            try {
                Files.delete(fontes.resolve(leftOver));
                deleted++;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        for (var root : output.roots()) {
            deleteEmptyFolders(fontes.resolve(root));
        }
        System.out.println("View contract: " + output.files().size() + " files, " + written + " written, " + deleted
                + " deleted");
    }

    /** Every generated file, by its path from {@code fontes/}; the javadoc is read from the sources under it. */
    public static Output render(Path fontes) {
        var contract = contract(fontes);
        checkFileNames(contract);
        var units = contract.units();
        var files = new TreeMap<Path, String>();
        var roots = new ArrayList<Path>();

        roots.add(TS_ROOT);
        for (var unit : units.entrySet()) {
            put(files, TS_ROOT.resolve(tsFile(unit.getKey())), typeScriptUnit(unit.getKey(), unit.getValue()));
        }
        for (var struct : contract.structs()) {
            put(files, TS_ROOT.resolve(tsFile(struct.type())), typeScriptStruct(struct));
        }

        roots.add(DART_ROOT);
        put(files, DART_ROOT.resolve("wire.dart"), dartWire());
        for (var unit : units.entrySet()) {
            put(files, DART_ROOT.resolve(dartFile(unit.getKey())), dartUnit(unit.getKey(), unit.getValue()));
        }
        for (var struct : contract.structs()) {
            put(files, DART_ROOT.resolve(dartFile(struct.type())), dartStruct(struct));
        }

        for (var client : JAVA.entrySet()) {
            var base = client.getKey() + ".contract";
            var sources = client.getValue();
            roots.add(sources.resolve(base.replace('.', '/')));
            put(files, sources.resolve(base.replace('.', '/')).resolve("ViewContract.java"), javaRuntime(base));
            for (var unit : units.entrySet()) {
                put(files, sources.resolve(javaFile(base, unit.getKey())),
                        javaUnit(base, unit.getKey(), unit.getValue()));
            }
            for (var struct : contract.structs()) {
                put(files, sources.resolve(javaFile(base, struct.type())), javaStruct(base, struct));
            }
        }
        return new Output(files, List.copyOf(roots));
    }

    /** The files under the generator's folders that it does not make, by their path from {@code fontes/}. */
    public static List<Path> leftOvers(Path fontes, Output output) {
        var out = new ArrayList<Path>();
        for (var root : output.roots()) {
            var folder = fontes.resolve(root);
            if (!Files.isDirectory(folder)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(folder)) {
                files.filter(Files::isRegularFile)
                        .map(fontes::relativize)
                        .filter(file -> !output.files().containsKey(file))
                        .sorted()
                        .forEach(out::add);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return out;
    }

    private static void put(Map<Path, String> files, Path path, String content) {
        if (files.put(path, content) != null) {
            throw new IllegalStateException("Two units write " + path);
        }
    }

    private static String readOrNull(Path path) {
        try {
            return Files.isRegularFile(path) ? Files.readString(path, StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void deleteEmptyFolders(Path root) {
        if (!Files.isDirectory(root)) {
            return;
        }
        try (Stream<Path> folders = Files.walk(root)) {
            for (var folder : folders.filter(Files::isDirectory).sorted(Comparator.reverseOrder()).toList()) {
                try (Stream<Path> entries = Files.list(folder)) {
                    if (entries.findAny().isEmpty() && !folder.equals(root)) {
                        Files.delete(folder);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // :: Reading the scopes

    /**
     * Refuses two scopes with one {@code CLASS_ID}: a client draws a view by the component registered under its id, so
     * the second would be drawn by the first one's.
     */
    public static void requireOwnClassIds(List<ScopeContract> scopes) {
        var byClassId = new HashMap<String, Class<?>>();
        for (var scope : scopes) {
            var first = byClassId.putIfAbsent(scope.classId(), scope.type());
            if (first != null) {
                throw new IllegalStateException(scope.type().getName() + " declares the CLASS_ID " + scope.classId()
                        + " of " + first.getName() + ": each scope needs its own");
            }
        }
    }

    /** The presentation's scopes with a {@code CLASS_ID}, by class name, and the structures they carry. */
    public static Contract contract(Path fontes) {
        var model = new ViewContractModel(new SourceDocs(SOURCES.stream().map(fontes::resolve).toList()));
        // the framework's dialogs carry the application's messages
        model.bind(ConfirmScope.class.getTypeParameters()[0], Message.class);
        model.bind(AlertScope.class.getTypeParameters()[0], Message.class);
        var out = new ArrayList<ScopeContract>();
        for (var type : scopeClasses()) {
            var classId = classIdOf(type);
            if (classId == null) {
                continue;
            }
            var events = new ArrayList<EventContract>();
            for (var declared : DeclaredEvents.of(type).values()) {
                var field = fieldOf(type, declared.field());
                events.add(new EventContract(declared.field(), declared.code(),
                        model.docOf(field.getDeclaringClass(), field.getName()),
                        model.paramsOf(field, declared.params(), declared.ciphered()), declared.silent()));
            }
            events.sort(Comparator.comparingInt(EventContract::code));
            out.add(new ScopeContract(type, classId, model.docOf(type), List.copyOf(events), model.stateOf(type)));
        }
        out.sort(Comparator.comparing((ScopeContract s) -> s.type().getName()));
        requireOwnClassIds(out);
        var structs = new ArrayList<>(model.structs.values());
        structs.sort(Comparator.comparing((Struct s) -> s.type().getName()));
        return new Contract(List.copyOf(out), List.copyOf(structs));
    }

    /**
     * Two classes that would write one file, or two scopes of one file with one name, fail here: a structure goes to a
     * file of its own, by its simple name, in its package, nested in a class or not.
     */
    private static void checkFileNames(Contract contract) {
        var files = new HashMap<String, String>();
        for (var top : contract.units().keySet()) {
            claim(files, top.getPackageName() + "/" + top.getSimpleName(), top.getName());
        }
        for (var struct : contract.structs()) {
            claim(files, struct.type().getPackageName() + "/" + struct.name(), struct.type().getName());
        }
        for (var unit : contract.units().values()) {
            var names = new HashMap<String, String>();
            for (var scope : unit) {
                claim(names, scope.base(), scope.type().getName());
            }
        }
    }

    private static void claim(Map<String, String> taken, String name, String owner) {
        var other = taken.putIfAbsent(name, owner);
        if (other != null && !other.equals(owner)) {
            throw new IllegalStateException(owner + " and " + other + " would both be " + name
                    + " in the contract: rename one");
        }
    }

    static Class<?> topOf(Class<?> type) {
        var top = type;
        while (top.getEnclosingClass() != null) {
            top = top.getEnclosingClass();
        }
        return top;
    }

    /** The folders of a class's file: its package, from the application's package when inside it. */
    static List<String> folders(Class<?> type) {
        var pkg = type.getPackageName();
        String rel;
        if (pkg.equals(APP_PACKAGE)) {
            rel = "";
        } else if (pkg.startsWith(APP_PACKAGE + ".")) {
            rel = pkg.substring(APP_PACKAGE.length() + 1);
        } else {
            rel = pkg;
        }
        return rel.isEmpty() ? List.of() : List.of(rel.split("\\."));
    }

    private static Field fieldOf(Class<?> type, String name) {
        for (var t = type; t != null; t = t.getSuperclass()) {
            try {
                return t.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                // in a superclass
            }
        }
        throw new IllegalStateException(type.getSimpleName() + " has no field " + name);
    }

    private static String classIdOf(Class<?> type) {
        try {
            Field field = type.getDeclaredField("CLASS_ID");
            int modifiers = field.getModifiers();
            if (!Modifier.isStatic(modifiers) || field.getType() != String.class) {
                return null;
            }
            return (String) field.get(null);
        } catch (NoSuchFieldException e) {
            return null;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(type.getName() + ".CLASS_ID is not public", e);
        }
    }

    /**
     * The scope classes that declare no {@code CLASS_ID}: none is drawn by any client, and the generator skips them. An
     * abstract one is a base, not a scope of its own, and is not listed.
     */
    public static List<String> scopesWithoutClassId() {
        var out = new ArrayList<String>();
        for (var type : scopeClasses()) {
            if (!Modifier.isAbstract(type.getModifiers()) && classIdOf(type) == null) {
                out.add(type.getName());
            }
        }
        return out;
    }

    /** Every scope class compiled with the presentation, nested ones included, and the framework's dialogs. */
    @SuppressWarnings("unchecked")
    private static List<Class<? extends Scope>> scopeClasses() {
        var out = new ArrayList<Class<? extends Scope>>();
        out.add(ConfirmScope.class);
        out.add(AlertScope.class);
        var loader = StoreApplication.class.getClassLoader();
        for (var name : classNames()) {
            try {
                var type = Class.forName(name, false, loader);
                if (Scope.class.isAssignableFrom(type) && type != Scope.class) {
                    out.add((Class<? extends Scope>) type);
                }
            } catch (ClassNotFoundException | LinkageError e) {
                throw new IllegalStateException("Cannot load " + name, e);
            }
        }
        return out;
    }

    private static List<String> classNames() {
        try {
            var location = Path.of(StoreApplication.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isDirectory(location)) {
                return classNamesIn(location);
            }
            try (var jar = FileSystems.newFileSystem(location)) {
                return classNamesIn(jar.getPath("/"));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> classNamesIn(Path root) throws IOException {
        var prefix = APP_PACKAGE.replace('.', '/');
        try (Stream<Path> files = Files.walk(root.resolve(prefix))) {
            return files.map(file -> root.relativize(file).toString().replace('\\', '/'))
                    .filter(name -> name.endsWith(".class") && !name.contains("$$"))
                    .map(name -> name.substring(0, name.length() - ".class".length()).replace('/', '.'))
                    .sorted()
                    .toList();
        }
    }

    // :: What a file refers to

    /**
     * The names a file gives the structures it refers to: the simple name, or, when the file already uses it for
     * something else, the simple name with a number.
     */
    private static final class LocalNames {

        private final Map<String, String> byJavaName = new LinkedHashMap<>();

        private final Set<String> taken = new LinkedHashSet<>();

        LocalNames(Iterable<String> declared) {
            declared.forEach(taken::add);
        }

        /** The file's own structure, under its own name. */
        LocalNames self(Struct struct) {
            byJavaName.put(struct.type().getName(), struct.name());
            return this;
        }

        String of(String javaName) {
            var known = byJavaName.get(javaName);
            if (known != null) {
                return known;
            }
            var simple = classOf(javaName).getSimpleName();
            var name = simple;
            for (int n = 2; !taken.add(name); n++) {
                name = simple + n;
            }
            byJavaName.put(javaName, name);
            return name;
        }

        /** The structures referred to, by Java name, with the name the file gives each, its own excluded. */
        Map<String, String> imports(String self) {
            var out = new LinkedHashMap<>(byJavaName);
            out.remove(self);
            return out;
        }
    }

    private static void refsOf(WireType type, Set<String> out) {
        switch (type) {
            case StructRef struct -> out.add(struct.javaName());
            case ListOf list -> refsOf(list.item(), out);
            case MapOf map -> refsOf(map.value(), out);
            default -> {
                // no structure
            }
        }
    }

    private static Set<String> refsOf(List<WireField> fields) {
        var out = new LinkedHashSet<String>();
        fields.forEach(field -> refsOf(field.type(), out));
        return out;
    }

    private static Set<String> refsOfUnit(List<ScopeContract> scopes) {
        var out = new LinkedHashSet<String>();
        for (var scope : scopes) {
            scope.state().forEach(field -> refsOf(field.type(), out));
            scope.events().forEach(event -> event.values().forEach(value -> refsOf(value.type(), out)));
        }
        return out;
    }

    private static Class<?> classOf(String javaName) {
        try {
            return Class.forName(javaName, false, StoreApplication.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    /** From the folders {@code a/b}: the file {@code a/b/C} is {@code ./C}, the file {@code a/x/C} is {@code ../x/C}. */
    private static String relative(List<String> fromFolders, List<String> toFolders, String toFile) {
        int common = 0;
        while (common < fromFolders.size() && common < toFolders.size()
                && fromFolders.get(common).equals(toFolders.get(common))) {
            common++;
        }
        var out = new StringBuilder(common == fromFolders.size() ? "./" : "../".repeat(fromFolders.size() - common));
        for (int i = common; i < toFolders.size(); i++) {
            out.append(toFolders.get(i)).append('/');
        }
        return out.append(toFile).toString();
    }

    private static List<String> declaredNames(List<ScopeContract> scopes, String... others) {
        var out = new ArrayList<String>(List.of(others));
        for (var scope : scopes) {
            out.add(scope.stateName());
            out.add(scope.emitterName());
        }
        return out;
    }

    // :: TypeScript

    static Path tsFile(Class<?> type) {
        return join(folders(type), type.getSimpleName() + ".ts");
    }

    static String typeScriptUnit(Class<?> top, List<ScopeContract> scopes) {
        var names = new LocalNames(declaredNames(scopes, "bridge"));
        refsOfUnit(scopes).forEach(names::of);
        var out = new StringBuilder();
        out.append("// ").append(GENERATED).append("\n");
        if (scopes.stream().anyMatch(scope -> !scope.events().isEmpty())) {
            out.append("import bridge from \"@root/bridge\"\n");
        }
        tsImports(out, folders(top), names.imports(null));
        for (var scope : scopes) {
            out.append("\n");
            tsDoc(out, "", scope.doc());
            out.append("export type ").append(scope.stateName()).append(" = {\n");
            tsFields(out, scope.state(), names);
            out.append("}\n");
            out.append("\n/** Sends the events of ").append(scope.name()).append(" for the view it is bound to. */\n");
            out.append("export class ").append(scope.emitterName()).append(" {\n");
            out.append("  static readonly CLASS_ID = \"").append(scope.classId()).append("\"\n");
            out.append("  /** The state of the scope it sends for: a type the bridge reads, with no value. */\n");
            out.append("  declare readonly state: ").append(scope.stateName()).append("\n\n");
            out.append("  /** @param view the view whose scope the events go to; its vsid is read at each send */\n");
            out.append("  constructor(private readonly view: { readonly vsid: string }) {}\n");
            for (var event : scope.events()) {
                out.append("\n");
                tsDoc(out, "  ", event.doc());
                out.append("  readonly ").append(event.field()).append(" = (");
                var first = true;
                for (var value : event.values()) {
                    out.append(first ? "" : ", ").append(value.argument()).append(": ")
                            .append(tsType(value.type(), names));
                    first = false;
                }
                out.append("): void => {\n");
                out.append("    const { vsid } = this.view\n");
                for (var value : event.values()) {
                    out.append("    bridge.").append(value.ciphered() ? "setSecretFormField" : "setFormField")
                            .append("(vsid, \"").append(value.name()).append("\", ").append(value.argument())
                            .append(")\n");
                }
                out.append("    bridge.").append(event.silent() ? "submitSilent" : "submit").append("(vsid, ")
                        .append(event.code()).append(")\n");
                out.append("  }\n");
            }
            out.append("}\n");
        }
        return out.toString();
    }

    static String typeScriptStruct(Struct struct) {
        var names = new LocalNames(List.of(struct.name())).self(struct);
        refsOf(struct.fields()).forEach(names::of);
        var out = new StringBuilder();
        out.append("// ").append(GENERATED).append("\n");
        tsImports(out, folders(struct.type()), names.imports(struct.type().getName()));
        out.append("\n");
        tsDoc(out, "", struct.doc());
        out.append("export type ").append(struct.name()).append(" = {\n");
        tsFields(out, struct.fields(), names);
        out.append("}\n");
        return out.toString();
    }

    private static void tsImports(StringBuilder out, List<String> from, Map<String, String> imports) {
        for (var ref : imports.entrySet()) {
            var type = classOf(ref.getKey());
            var simple = type.getSimpleName();
            var local = ref.getValue();
            out.append("import type { ").append(simple).append(local.equals(simple) ? "" : " as " + local)
                    .append(" } from \"").append(relative(from, folders(type), simple)).append("\"\n");
        }
    }

    private static void tsFields(StringBuilder out, List<WireField> fields, LocalNames names) {
        for (var field : fields) {
            tsDoc(out, "  ", field.doc());
            out.append("  ").append(field.name()).append(field.always() ? ": " : "?: ")
                    .append(tsType(field.type(), names)).append("\n");
        }
    }

    private static String tsType(WireType type, LocalNames names) {
        return switch (type) {
            case Scalar scalar -> switch (scalar.kind()) {
                case BOOLEAN -> "boolean";
                case INT, LONG, DOUBLE -> "number";
                case STRING -> "string";
            };
            case ListOf list -> {
                var item = tsType(list.item(), names);
                yield item.matches("\\w+") ? item + "[]" : "Array<" + item + ">";
            }
            case MapOf map -> "Record<string, " + tsType(map.value(), names) + ">";
            case StructRef struct -> names.of(struct.javaName());
            default -> "unknown";
        };
    }

    private static void tsDoc(StringBuilder out, String indent, String doc) {
        if (doc != null) {
            out.append(indent).append("/** ").append(doc).append(" */\n");
        }
    }

    // :: Dart

    static Path dartFile(Class<?> type) {
        return join(folders(type), snake(type.getSimpleName()) + ".dart");
    }

    static String dartWire() {
        return "// " + GENERATED + "\n" + """
                // Conversions from what the wire carries: a value of another kind reads as null.

                bool? wireBool(Object? v) => v is bool ? v : null;

                int? wireInt(Object? v) => v is num ? v.toInt() : null;

                double? wireDouble(Object? v) => v is num ? v.toDouble() : null;

                String? wireString(Object? v) => v is String ? v : null;

                List<T>? wireList<T>(Object? v, T? Function(Object?) item) =>
                    v is List ? [for (final e in v) ?item(e)] : null;

                Map<String, T>? wireMap<T>(Object? v, T? Function(Object?) item) => v is Map
                    ? {for (final e in v.entries) if (item(e.value) case final T x) '${e.key}': x}
                    : null;
                """;
    }

    static String dartUnit(Class<?> top, List<ScopeContract> scopes) {
        var names = new LocalNames(declaredNames(scopes));
        refsOfUnit(scopes).forEach(names::of);
        var out = new StringBuilder();
        out.append("// ").append(GENERATED).append("\n");
        out.append("import 'package:remote_bridge_flutter/remote_bridge_flutter.dart';\n\n");
        dartImports(out, folders(top), names.imports(null));
        for (var scope : scopes) {
            out.append("\n");
            dartDoc(out, "", scope.doc());
            out.append("final class ").append(scope.stateName()).append(" {\n");
            out.append("  const ").append(scope.stateName()).append("(this.json);\n\n");
            out.append("  /// The scope as the wire carries it.\n");
            out.append("  final Map<String, dynamic> json;\n");
            dartGetters(out, scope.state(), names);
            out.append("}\n");
            out.append("\n/// Sends the events of ").append(scope.name()).append(" for the view it is bound to.\n");
            out.append("final class ").append(scope.emitterName()).append(" {\n");
            out.append("  const ").append(scope.emitterName()).append("(this.view);\n\n");
            out.append("  static const classId = '").append(scope.classId()).append("';\n\n");
            out.append("  /// The view whose scope the events go to.\n");
            out.append("  final BaseViewState view;\n");
            for (var event : scope.events()) {
                out.append("\n");
                dartDoc(out, "  ", event.doc());
                out.append("  void ").append(event.field()).append("(");
                var first = true;
                for (var value : event.values()) {
                    out.append(first ? "" : ", ").append(dartParamType(value.type(), names)).append(' ')
                            .append(value.argument());
                    first = false;
                }
                out.append(") {\n");
                for (var value : event.values()) {
                    out.append("    view.").append(value.ciphered() ? "setSecretFormField" : "setFormField")
                            .append("('").append(value.name()).append("', ").append(value.argument()).append(");\n");
                }
                out.append("    view.").append(event.silent() ? "submitSilent" : "submit").append('(')
                        .append(event.code()).append(");\n");
                out.append("  }\n");
            }
            out.append("}\n");
        }
        return withoutUnusedWire(out.toString());
    }

    static String dartStruct(Struct struct) {
        var names = new LocalNames(List.of(struct.name())).self(struct);
        refsOf(struct.fields()).forEach(names::of);
        var out = new StringBuilder();
        out.append("// ").append(GENERATED).append("\n");
        dartImports(out, folders(struct.type()), names.imports(struct.type().getName()));
        out.append("\n");
        dartDoc(out, "", struct.doc());
        out.append("final class ").append(struct.name()).append(" {\n");
        out.append("  const ").append(struct.name()).append("(this.json);\n\n");
        out.append("  /// The object as the wire carries it.\n");
        out.append("  final Map<String, dynamic> json;\n\n");
        out.append("  static ").append(struct.name()).append("? of(Object? raw) =>\n");
        out.append("      raw is Map ? ").append(struct.name()).append("(raw.cast<String, dynamic>()) : null;\n");
        dartGetters(out, struct.fields(), names);
        out.append("}\n");
        return withoutUnusedWire(out.toString());
    }

    /** Leaves out the import of {@code wire.dart} from a Dart file that reads nothing through it. */
    private static String withoutUnusedWire(String dart) {
        var lines = dart.split("\n", -1);
        var body = new StringBuilder();
        for (var line : lines) {
            if (!line.startsWith("import ")) {
                body.append(line).append('\n');
            }
        }
        if (Pattern.compile("\\bwire[A-Z]").matcher(body).find()) {
            return dart;
        }
        return Pattern.compile("(?m)^import '[^']*wire\\.dart';\n").matcher(dart).replaceFirst("");
    }

    private static void dartImports(StringBuilder out, List<String> from, Map<String, String> imports) {
        out.append("import '").append(relative(from, List.of(), "wire.dart")).append("';\n");
        for (var ref : imports.entrySet()) {
            var type = classOf(ref.getKey());
            var simple = type.getSimpleName();
            var local = ref.getValue();
            out.append("import '").append(relative(from, folders(type), snake(simple) + ".dart")).append("'");
            // Dart imports no name under another: a structure whose name the file takes goes behind a prefix
            out.append(local.equals(simple) ? " show " + simple : " as " + dartPrefix(local)).append(";\n");
        }
    }

    /** What a Dart file writes for a structure it refers to: its name, or its name behind the file's prefix. */
    private static String dartRef(String javaName, LocalNames names) {
        var local = names.of(javaName);
        var simple = classOf(javaName).getSimpleName();
        return local.equals(simple) ? simple : dartPrefix(local) + "." + simple;
    }

    private static String dartPrefix(String local) {
        return "p" + local;
    }

    private static void dartGetters(StringBuilder out, List<WireField> fields, LocalNames names) {
        for (var field : fields) {
            out.append("\n");
            dartDoc(out, "  ", field.doc());
            var read = dartRead(field.type(), "json['" + field.name() + "']", names);
            var type = dartType(field.type(), names);
            if (field.always() && field.type() instanceof Scalar scalar) {
                var fallback = switch (scalar.kind()) {
                    case BOOLEAN -> "false";
                    case INT, LONG -> "0";
                    case DOUBLE -> "0.0";
                    case STRING -> "''";
                };
                out.append("  ").append(type).append(" get ").append(dartName(field.name())).append(" => ").append(read)
                        .append(" ?? ").append(fallback).append(";\n");
            } else {
                var nullable = type.equals("Object") ? "Object?" : type + "?";
                out.append("  ").append(nullable).append(" get ").append(dartName(field.name())).append(" => ")
                        .append(read).append(";\n");
            }
        }
    }

    /** A Dart getter's name: the field's, unless Dart keeps it ({@code hashCode}...). */
    private static String dartName(String name) {
        return switch (name) {
            case "hashCode", "runtimeType", "toString", "json", "noSuchMethod" -> name + "_";
            default -> name;
        };
    }

    private static String dartRead(WireType type, String expr, LocalNames names) {
        return switch (type) {
            case Scalar scalar -> switch (scalar.kind()) {
                case BOOLEAN -> "wireBool(" + expr + ")";
                case INT, LONG -> "wireInt(" + expr + ")";
                case DOUBLE -> "wireDouble(" + expr + ")";
                case STRING -> "wireString(" + expr + ")";
            };
            case ListOf list -> "wireList(" + expr + ", (e) => " + dartRead(list.item(), "e", names) + ")";
            case MapOf map -> "wireMap(" + expr + ", (e) => " + dartRead(map.value(), "e", names) + ")";
            case StructRef struct -> dartRef(struct.javaName(), names) + ".of(" + expr + ")";
            default -> expr;
        };
    }

    private static String dartType(WireType type, LocalNames names) {
        return switch (type) {
            case Scalar scalar -> switch (scalar.kind()) {
                case BOOLEAN -> "bool";
                case INT, LONG -> "int";
                case DOUBLE -> "double";
                case STRING -> "String";
            };
            case ListOf list -> "List<" + dartType(list.item(), names) + ">";
            case MapOf map -> "Map<String, " + dartType(map.value(), names) + ">";
            case StructRef struct -> dartRef(struct.javaName(), names);
            default -> "Object";
        };
    }

    private static String dartParamType(WireType type, LocalNames names) {
        var base = dartType(type, names);
        return base.equals("Object") ? "Object?" : base;
    }

    private static void dartDoc(StringBuilder out, String indent, String doc) {
        if (doc != null) {
            out.append(indent).append("/// ").append(doc).append("\n");
        }
    }

    // :: Java

    static String javaPackage(String base, Class<?> type) {
        var folders = folders(type);
        return folders.isEmpty() ? base : base + "." + String.join(".", folders);
    }

    static String javaClass(Class<?> type) {
        return type.getSimpleName() + "Contract";
    }

    static Path javaFile(String base, Class<?> type) {
        return Path.of(javaPackage(base, type).replace('.', '/'), javaClass(type) + ".java");
    }

    static String javaRuntime(String base) {
        return "package " + base + ";\n\n" + """
                import java.util.List;
                import java.util.Map;

                /** What every generated contract of the client uses. %s */
                public final class ViewContract {

                    /** Where a view sends its events: each client implements it once, over its own bridge. */
                    public interface EventSink {

                        /** Sends the event of the given code with its form data. */
                        void send(int code, Map<String, Object> form);

                        /**
                         * Sends an event the view fires without the user (what it measured): the page does not show
                         * itself busy waiting for its answer. A client with no busy state sends it as any other.
                         */
                        void sendSilent(int code, Map<String, Object> form);

                        /** What goes in the form data for a text the client ciphers with the key of its connection. */
                        Object secret(String clearText);
                    }

                    /** Conversions from what the wire carries: a value of another kind reads as {@code null}. */
                    public static final class Wire {

                        public static Boolean bool(Object v) {
                            return v instanceof Boolean ? (Boolean) v : null;
                        }

                        public static Integer integer(Object v) {
                            return v instanceof Number ? Integer.valueOf(((Number) v).intValue()) : null;
                        }

                        public static Long longValue(Object v) {
                            return v instanceof Number ? Long.valueOf(((Number) v).longValue()) : null;
                        }

                        public static Double doubleValue(Object v) {
                            return v instanceof Number ? Double.valueOf(((Number) v).doubleValue()) : null;
                        }

                        public static String string(Object v) {
                            return v instanceof String ? (String) v : null;
                        }

                        public static List<?> list(Object v) {
                            return v instanceof List ? (List<?>) v : null;
                        }

                        @SuppressWarnings("unchecked")
                        public static Map<String, Object> object(Object v) {
                            return v instanceof Map ? (Map<String, Object>) v : null;
                        }

                        private Wire() {
                        }
                    }

                    private ViewContract() {
                    }
                }
                """.formatted(GENERATED);
    }

    /**
     * The names a Java file gives the structures it refers to: the contract class's simple name, imported, or its
     * whole name when the file takes the simple one.
     */
    private static Map<String, String> javaNames(String base, String pkg, Set<String> refs, Set<String> declared,
            Set<String> imports) {
        var out = new LinkedHashMap<String, String>();
        var taken = new LinkedHashSet<>(declared);
        for (var ref : refs) {
            var type = classOf(ref);
            var simple = javaClass(type);
            var refPkg = javaPackage(base, type);
            if (taken.add(simple)) {
                out.put(ref, simple);
                if (!refPkg.equals(pkg)) {
                    imports.add(refPkg + "." + simple);
                }
            } else {
                out.put(ref, refPkg + "." + simple);
            }
        }
        return out;
    }

    static String javaUnit(String base, Class<?> top, List<ScopeContract> scopes) {
        var pkg = javaPackage(base, top);
        var declared = new LinkedHashSet<String>(List.of(javaClass(top), "ViewContract", "EventSink"));
        declared.addAll(declaredNames(scopes));
        var imports = new TreeSet<String>(List.of("java.util.Collections", "java.util.Map"));
        var names = javaNames(base, pkg, refsOfUnit(scopes), declared, imports);
        imports.add(base + ".ViewContract.EventSink");
        if (scopes.stream().anyMatch(scope -> !scope.events().isEmpty())) {
            imports.add("java.util.HashMap");
        }
        if (scopes.stream().anyMatch(scope -> scope.state().stream().anyMatch(f -> f.type() instanceof ListOf))) {
            imports.add("java.util.ArrayList");
            imports.add("java.util.List");
        }
        if (scopes.stream().anyMatch(scope -> scope.state().stream().anyMatch(f -> f.type() instanceof MapOf))) {
            imports.add("java.util.LinkedHashMap");
        }
        if (!pkg.equals(base)) {
            imports.add(base + ".ViewContract");
        }
        var out = new StringBuilder();
        out.append("package ").append(pkg).append(";\n\n");
        javaImports(out, imports);
        javaDoc(out, "", "The contract of " + top.getSimpleName() + " and the scopes nested in it. " + GENERATED);
        out.append("public final class ").append(javaClass(top)).append(" {\n");
        for (var scope : scopes) {
            javaScopeMembers(out, scope, names);
        }
        out.append("\n    private ").append(javaClass(top)).append("() {\n    }\n");
        out.append("}\n");
        return out.toString();
    }

    private static void javaScopeMembers(StringBuilder out, ScopeContract scope, Map<String, String> names) {
        var indent = "        ";
        out.append("\n");
        javaDoc(out, "    ", "Sends the events of " + scope.name() + " for the view it is bound to; "
                + "the class id is the one its views register under.");
        out.append("    public static final class ").append(scope.emitterName()).append(" {\n");
        out.append("\n").append(indent).append("public static final String CLASS_ID = \"").append(scope.classId())
                .append("\";\n");
        out.append("\n").append(indent).append("private final EventSink sink;\n");
        out.append("\n").append(indent).append("/** @param sink the view's sink, which sends to its scope */\n");
        out.append(indent).append("public ").append(scope.emitterName()).append("(EventSink sink) {\n")
                .append(indent).append("    this.sink = sink;\n").append(indent).append("}\n");
        for (var event : scope.events()) {
            out.append("\n");
            javaDoc(out, indent, event.doc());
            out.append(indent).append("public void ").append(event.field()).append("(");
            var first = true;
            for (var value : event.values()) {
                out.append(first ? "" : ", ").append(javaType(value.type(), names)).append(' ')
                        .append(value.argument());
                first = false;
            }
            out.append(") {\n");
            out.append(indent).append("    Map<String, Object> form = new HashMap<String, Object>();\n");
            for (var value : event.values()) {
                out.append(indent).append("    form.put(\"").append(value.name()).append("\", ")
                        .append(value.ciphered() ? "sink.secret(" + value.argument() + ")" : value.argument())
                        .append(");\n");
            }
            out.append(indent).append("    sink.").append(event.silent() ? "sendSilent" : "send").append('(')
                    .append(event.code()).append(", form);\n");
            out.append(indent).append("}\n");
        }
        out.append("    }\n");
        indent = "    ";
        var inner = indent + "    ";
        out.append("\n");
        javaDoc(out, indent, scope.doc() != null ? scope.doc() : scope.name() + " as the wire carries it, typed.");
        out.append(indent).append("public static final class ").append(scope.stateName()).append(" {\n\n");
        out.append(inner).append("private final Map<String, Object> json;\n\n");
        out.append(inner).append("/** @param json the scope's values; {@code null} reads as no values */\n");
        out.append(inner).append("public ").append(scope.stateName()).append("(Map<String, Object> json) {\n");
        out.append(inner).append("    this.json = json != null ? json : Collections.<String, Object>emptyMap();\n");
        out.append(inner).append("}\n\n");
        out.append(inner).append("/** The scope as the wire carries it. */\n");
        out.append(inner).append("public Map<String, Object> json() {\n");
        out.append(inner).append("    return json;\n");
        out.append(inner).append("}\n");
        javaGetters(out, inner, scope.state(), names);
        out.append(indent).append("}\n");
    }

    static String javaStruct(String base, Struct struct) {
        var pkg = javaPackage(base, struct.type());
        var self = javaClass(struct.type());
        var imports = new TreeSet<String>(List.of("java.util.Map"));
        var refs = refsOf(struct.fields());
        refs.remove(struct.type().getName());
        var names = javaNames(base, pkg, refs, new LinkedHashSet<>(List.of(self, "ViewContract")), imports);
        names.put(struct.type().getName(), self);
        if (struct.fields().stream().anyMatch(f -> f.type() instanceof ListOf)) {
            imports.add("java.util.ArrayList");
            imports.add("java.util.List");
        }
        if (struct.fields().stream().anyMatch(f -> f.type() instanceof MapOf)) {
            imports.add("java.util.LinkedHashMap");
        }
        if (!pkg.equals(base)) {
            imports.add(base + ".ViewContract");
        }
        var out = new StringBuilder();
        out.append("package ").append(pkg).append(";\n\n");
        javaImports(out, imports);
        javaDoc(out, "", struct.doc() != null ? struct.doc() + " " + GENERATED : GENERATED);
        out.append("public final class ").append(self).append(" {\n\n");
        out.append("    private final Map<String, Object> json;\n\n");
        out.append("    private ").append(self).append("(Map<String, Object> json) {\n");
        out.append("        this.json = json;\n");
        out.append("    }\n\n");
        out.append("    /** The structure over the object; {@code null} when it is not one. */\n");
        out.append("    public static ").append(self).append(" of(Object raw) {\n");
        out.append("        return raw instanceof Map ? new ").append(self)
                .append("(ViewContract.Wire.object(raw)) : null;\n");
        out.append("    }\n\n");
        out.append("    /** The object as the wire carries it. */\n");
        out.append("    public Map<String, Object> json() {\n");
        out.append("        return json;\n");
        out.append("    }\n");
        javaGetters(out, "    ", struct.fields(), names);
        out.append("}\n");
        return out.toString();
    }

    private static void javaImports(StringBuilder out, Set<String> imports) {
        String group = null;
        for (var name : imports) {
            var head = name.startsWith("java.") ? "java" : "other";
            if (group != null && !group.equals(head)) {
                out.append("\n");
            }
            group = head;
            out.append("import ").append(name).append(";\n");
        }
        out.append("\n");
    }

    private static void javaGetters(StringBuilder out, String indent, List<WireField> fields,
            Map<String, String> names) {
        for (var field : fields) {
            out.append("\n");
            javaDoc(out, indent, field.doc());
            var type = field.type();
            var raw = "json.get(\"" + field.name() + "\")";
            if (field.always() && type instanceof Scalar scalar) {
                var primitive = switch (scalar.kind()) {
                    case BOOLEAN -> "boolean";
                    case INT -> "int";
                    case LONG -> "long";
                    case DOUBLE -> "double";
                    case STRING -> "String";
                };
                var fallback = switch (scalar.kind()) {
                    case BOOLEAN -> "false";
                    case INT -> "0";
                    case LONG -> "0L";
                    case DOUBLE -> "0.0";
                    case STRING -> "\"\"";
                };
                out.append(indent).append("public ").append(primitive).append(' ').append(field.name())
                        .append("() {\n");
                out.append(indent).append("    ").append(javaType(type, names)).append(" value = ")
                        .append(javaRead(type, raw, names)).append(";\n");
                out.append(indent).append("    return value != null ? value : ").append(fallback).append(";\n");
                out.append(indent).append("}\n");
                continue;
            }
            out.append(indent).append("public ").append(javaType(type, names)).append(' ').append(field.name())
                    .append("() {\n");
            if (type instanceof ListOf list) {
                var item = javaType(list.item(), names);
                out.append(indent).append("    List<?> raw = ViewContract.Wire.list(").append(raw).append(");\n");
                out.append(indent).append("    if (raw == null) {\n");
                out.append(indent).append("        return null;\n");
                out.append(indent).append("    }\n");
                out.append(indent).append("    List<").append(item).append("> out = new ArrayList<").append(item)
                        .append(">();\n");
                out.append(indent).append("    for (Object item : raw) {\n");
                out.append(indent).append("        ").append(item).append(" value = ")
                        .append(javaRead(list.item(), "item", names)).append(";\n");
                out.append(indent).append("        if (value != null) {\n");
                out.append(indent).append("            out.add(value);\n");
                out.append(indent).append("        }\n");
                out.append(indent).append("    }\n");
                out.append(indent).append("    return out;\n");
            } else if (type instanceof MapOf map) {
                var value = javaType(map.value(), names);
                out.append(indent).append("    Map<String, Object> raw = ViewContract.Wire.object(").append(raw)
                        .append(");\n");
                out.append(indent).append("    if (raw == null) {\n");
                out.append(indent).append("        return null;\n");
                out.append(indent).append("    }\n");
                out.append(indent).append("    Map<String, ").append(value)
                        .append("> out = new LinkedHashMap<String, ").append(value).append(">();\n");
                out.append(indent).append("    for (Map.Entry<String, Object> entry : raw.entrySet()) {\n");
                out.append(indent).append("        ").append(value).append(" value = ")
                        .append(javaRead(map.value(), "entry.getValue()", names)).append(";\n");
                out.append(indent).append("        if (value != null) {\n");
                out.append(indent).append("            out.put(entry.getKey(), value);\n");
                out.append(indent).append("        }\n");
                out.append(indent).append("    }\n");
                out.append(indent).append("    return out;\n");
            } else {
                out.append(indent).append("    return ").append(javaRead(type, raw, names)).append(";\n");
            }
            out.append(indent).append("}\n");
        }
    }

    private static String javaRead(WireType type, String expr, Map<String, String> names) {
        return switch (type) {
            case Scalar scalar -> switch (scalar.kind()) {
                case BOOLEAN -> "ViewContract.Wire.bool(" + expr + ")";
                case INT -> "ViewContract.Wire.integer(" + expr + ")";
                case LONG -> "ViewContract.Wire.longValue(" + expr + ")";
                case DOUBLE -> "ViewContract.Wire.doubleValue(" + expr + ")";
                case STRING -> "ViewContract.Wire.string(" + expr + ")";
            };
            case StructRef struct -> names.get(struct.javaName()) + ".of(" + expr + ")";
            // A list or a map inside a list or a map goes as the wire carries it
            case ListOf list -> "ViewContract.Wire.list(" + expr + ")";
            case MapOf map -> "ViewContract.Wire.object(" + expr + ")";
            default -> expr;
        };
    }

    private static String javaType(WireType type, Map<String, String> names) {
        return switch (type) {
            case Scalar scalar -> switch (scalar.kind()) {
                case BOOLEAN -> "Boolean";
                case INT -> "Integer";
                case LONG -> "Long";
                case DOUBLE -> "Double";
                case STRING -> "String";
            };
            case StructRef struct -> names.get(struct.javaName());
            case ListOf list -> list.item() instanceof ListOf || list.item() instanceof MapOf ? "List<?>"
                    : "List<" + javaType(list.item(), names) + ">";
            case MapOf map -> map.value() instanceof ListOf || map.value() instanceof MapOf ? "Map<String, Object>"
                    : "Map<String, " + javaType(map.value(), names) + ">";
            default -> "Object";
        };
    }

    private static void javaDoc(StringBuilder out, String indent, String doc) {
        if (doc != null) {
            out.append(indent).append("/** ").append(doc.replace("@", "&#64;")).append(" */\n");
        }
    }

    // :: Names

    private static Path join(List<String> folders, String file) {
        var path = Path.of("");
        for (var folder : folders) {
            path = path.resolve(folder);
        }
        return path.resolve(file);
    }

    /** {@code CartItemScope} → {@code cart_item_scope}. */
    static String snake(String name) {
        var out = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isUpperCase(c) && i > 0) {
                out.append('_');
            }
            out.append(Character.toLowerCase(c));
        }
        return out.toString();
    }

    private static Map<String, Path> javaClients() {
        var out = new LinkedHashMap<String, Path>();
        out.put("br.com.wdc.store.view.remote.shell.teavm", Path.of(REMOTE + "remote.shell.teavm/src/main/java"));
        out.put("br.com.wdc.store.view.remote.shell.swt", Path.of(REMOTE + "remote.shell.swt/src/main/java"));
        out.put("br.com.wdc.store.view.remote.shell.cn1", Path.of(REMOTE + "remote.shell.cn1/common/src/main/java"));
        out.put("br.com.wdc.store.view.remote.shell.probe.store", Path.of(REMOTE + "remote.shell.probe/src/main/java"));
        return out;
    }
}
