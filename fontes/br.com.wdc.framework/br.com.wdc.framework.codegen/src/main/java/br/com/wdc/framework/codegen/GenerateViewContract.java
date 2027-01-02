package br.com.wdc.framework.codegen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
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
import br.com.wdc.framework.codegen.ViewContractModel.EnumRef;
import br.com.wdc.framework.codegen.ViewContractModel.SortOf;
import br.com.wdc.framework.codegen.ViewContractModel.EnumType;
import br.com.wdc.framework.codegen.ViewContractModel.FileRef;
import br.com.wdc.framework.codegen.ViewContractModel.Kind;
import br.com.wdc.framework.codegen.ViewContractModel.ListOf;
import br.com.wdc.framework.codegen.ViewContractModel.MapOf;
import br.com.wdc.framework.codegen.ViewContractModel.Scalar;
import br.com.wdc.framework.codegen.ViewContractModel.Struct;
import br.com.wdc.framework.codegen.ViewContractModel.StructRef;
import br.com.wdc.framework.codegen.ViewContractModel.WireField;
import br.com.wdc.framework.codegen.ViewContractModel.WireParam;
import br.com.wdc.framework.codegen.ViewContractModel.WireType;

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
 * So does each enum they carry, wherever it is met (a field, a structure's field, a list's item, an event's value): it
 * goes out by its constants' names, and each client gets a type that holds only those names, in their order, with
 * their javadoc.
 * </p>
 *
 * <p>
 * <b>One file per unit.</b> Each top-level scope class is a file, with the scopes nested in it ({@code CartScope}
 * holds {@code CartItemScope}); each structure is a file. A file sits at the path of its Java package, taken from the
 * presentation's root package ({@code <root>.presenter.restricted.cart} → {@code presenter/restricted/cart}; a class
 * outside it, at its whole package), so two scopes of different screens may share a simple name, and a view imports
 * only what it draws:
 * </p>
 * <ul>
 * <li>TypeScript: {@code <root>/presenter/restricted/cart/CartScope.ts}, exporting {@code CartState},
 * {@code CartEmitter} and the same for each nested scope; the emitters import the bridge from the path the
 * configuration names ({@code @root/bridge} by default). Beside it, {@code CartScope.id.ts} exports each scope's
 * {@code CLASS_ID} alone ({@code CartId}) and imports nothing, for a page that registers a view under it before the
 * view's script, which brings the emitter, comes;</li>
 * <li>Dart: {@code <root>/presenter/restricted/cart/cart_scope.dart}, with {@code wire.dart} at the root;</li>
 * <li>Java clients (Java 8 syntax): {@code <client>.contract.presenter.restricted.cart.CartScopeContract}, a structure
 * {@code ...ProductInfoContract}, and {@code <client>.contract.ViewContract} with the {@code EventSink} each client
 * implements once over its bridge.</li>
 * </ul>
 * <p>
 * Each target is optional, and the generator owns its folder: {@link GeneratedFiles#write()} writes the files that
 * changed and deletes those no scope makes any more, and a guard test fails, with
 * {@link GeneratedFiles#assertFresh()}, while a file is stale, missing or left over.
 * </p>
 *
 * <pre>
 * var config = new GenerateViewContract.Config(base)
 *         .withPresentation("br.com.wdc.petshop.presentation")
 *         .withDialogMessage(Message.class)
 *         .withSources(Path.of("petshop.presentation/src/main/java"))
 *         .withTypeScript(Path.of("petshop.shell.solid/src/generated/contract"))
 *         .withBridgeImport("@root/bridge");
 * GenerateViewContract.render(config).write();
 * </pre>
 */
public final class GenerateViewContract {

    private static final String GENERATED = "Generated by GenerateViewContract from the presentation's scopes: do not edit.";

    /**
     * What the generator reads and where it writes, each path from {@code base}: the presentation's root package, the
     * sources the javadoc is read from, and each target, all optional.
     */
    public static final class Config {

        private final Path base;
        private String presentation;
        private ClassLoader loader;
        private Class<?> dialogMessage;
        private List<Class<? extends Scope>> frameworkScopes = List.of(ConfirmScope.class, AlertScope.class);
        private List<Path> sources = List.of();
        private Path typeScript;
        private String bridgeImport = "@root/bridge";
        private Path dart;
        private String dartBridgeImport = "package:remote_bridge_flutter/remote_bridge_flutter.dart";
        private final Map<String, Path> java = new LinkedHashMap<>();

        /** A configuration whose paths are taken from {@code base}. */
        public Config(Path base) {
            this.base = base.toAbsolutePath().normalize();
        }

        public Path base() {
            return base;
        }

        /** The presentation's root package: its scopes, nested ones included, are read from it. */
        public Config withPresentation(String rootPackage) {
            this.presentation = rootPackage;
            return this;
        }

        public String presentation() {
            return presentation;
        }

        /** The loader the scopes are read with; without one, the thread's. */
        public Config withClassLoader(ClassLoader loader) {
            this.loader = loader;
            return this;
        }

        public ClassLoader classLoader() {
            if (loader != null) {
                return loader;
            }
            var context = Thread.currentThread().getContextClassLoader();
            return context != null ? context : GenerateViewContract.class.getClassLoader();
        }

        /** The application's message type, which the framework's dialogs ({@code ConfirmScope}, {@code AlertScope}) carry. */
        public Config withDialogMessage(Class<?> message) {
            this.dialogMessage = message;
            return this;
        }

        public Class<?> dialogMessage() {
            return dialogMessage;
        }

        /** The framework's scopes drawn too, besides the presentation's: by default its dialogs. */
        public Config withFrameworkScopes(List<Class<? extends Scope>> scopes) {
            this.frameworkScopes = List.copyOf(scopes);
            return this;
        }

        public List<Class<? extends Scope>> frameworkScopes() {
            return frameworkScopes;
        }

        /** The source folders the javadoc of the scopes and of what they carry is read from. */
        public Config withSources(Path... sources) {
            this.sources = List.of(sources);
            return this;
        }

        public List<Path> sources() {
            return sources;
        }

        /** The folder of the TypeScript contract, which the generator owns. */
        public Config withTypeScript(Path root) {
            this.typeScript = root;
            return this;
        }

        public Path typeScript() {
            return typeScript;
        }

        /** The path the TypeScript emitters import the bridge from ({@code import bridge from "<path>"}). */
        public Config withBridgeImport(String path) {
            this.bridgeImport = path;
            return this;
        }

        public String bridgeImport() {
            return bridgeImport;
        }

        /** The folder of the Dart contract, which the generator owns. */
        public Config withDart(Path root) {
            this.dart = root;
            return this;
        }

        public Path dart() {
            return dart;
        }

        /** The library the Dart contract imports the bridge from. */
        public Config withDartBridgeImport(String uri) {
            this.dartBridgeImport = uri;
            return this;
        }

        public String dartBridgeImport() {
            return dartBridgeImport;
        }

        /** A Java client: the package its contract goes under ({@code <package>.contract}) and its source folder. */
        public Config withJava(String clientPackage, Path sources) {
            this.java.put(clientPackage, sources);
            return this;
        }

        public Map<String, Path> java() {
            return Collections.unmodifiableMap(java);
        }
    }

    private final Config config;

    private final String appPackage;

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

        /** Its class id's constant, in the TypeScript file of the ids: {@code LoginId}. */
        public String idName() {
            return base() + "Id";
        }

        /** The emitter of its events, bound to one view, with the class id: {@code LoginEmitter}. */
        public String emitterName() {
            return base() + "Emitter";
        }
    }

    /**
     * One event: the field that holds it, its code, its doc, the values it sends, and whether the view fires it without
     * the user ({@code silent}: it goes without showing the page busy). A field of a form is written as one, named by
     * the field ({@code isField}: its writer keeps the view's state of it too): a live one as a silent event, one that
     * goes with the next event as values kept ({@code keeps}), with no code.
     */
    public record EventContract(String field, int code, String doc, List<WireParam> values, boolean silent,
            boolean keeps, boolean isField) {

        /** The form data names it reads, in order. */
        public List<String> params() {
            return values.stream().map(WireParam::name).toList();
        }
    }

    /** The scopes and the structures they carry. */
    public record Contract(List<ScopeContract> scopes, List<Struct> structs, List<EnumType> enums) {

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

    private GenerateViewContract(Config config) {
        if (config.presentation() == null) {
            throw new IllegalStateException("The view contract needs the presentation's root package");
        }
        this.config = config;
        this.appPackage = config.presentation();
    }

    /** Every file of the configured targets, by its path from the configuration's base, and the folders it owns. */
    public static GeneratedFiles render(Config config) {
        return new GenerateViewContract(config).render();
    }

    /** The presentation's scopes with a {@code CLASS_ID}, by class name, and the structures they carry. */
    public static Contract contract(Config config) {
        return new GenerateViewContract(config).contract();
    }

    /**
     * The scope classes of the presentation that declare no {@code CLASS_ID}: none is drawn by any client, and the
     * generator skips them. An abstract one is a base, not a scope of its own, and is not listed.
     */
    public static List<String> scopesWithoutClassId(Config config) {
        return new GenerateViewContract(config).scopesWithoutClassId();
    }

    private GeneratedFiles render() {
        var contract = contract();
        checkFileNames(contract);
        var units = contract.units();
        var files = new TreeMap<Path, String>();
        var roots = new ArrayList<Path>();

        var tsRoot = config.typeScript();
        if (tsRoot != null) {
            roots.add(tsRoot);
            put(files, tsRoot.resolve("iso.ts"), typeScriptIso());
            for (var unit : units.entrySet()) {
                put(files, tsRoot.resolve(tsFile(unit.getKey())), typeScriptUnit(unit.getKey(), unit.getValue()));
                put(files, tsRoot.resolve(tsIdsFile(unit.getKey())), typeScriptIds(unit.getValue()));
            }
            for (var struct : contract.structs()) {
                put(files, tsRoot.resolve(tsFile(struct.type())), typeScriptStruct(struct));
            }
            for (var type : contract.enums()) {
                put(files, tsRoot.resolve(tsFile(type.type())), typeScriptEnum(type));
            }
        }

        var dartRoot = config.dart();
        if (dartRoot != null) {
            roots.add(dartRoot);
            put(files, dartRoot.resolve("wire.dart"), dartWire());
            for (var unit : units.entrySet()) {
                put(files, dartRoot.resolve(dartFile(unit.getKey())), dartUnit(unit.getKey(), unit.getValue()));
            }
            for (var struct : contract.structs()) {
                put(files, dartRoot.resolve(dartFile(struct.type())), dartStruct(struct));
            }
            for (var type : contract.enums()) {
                put(files, dartRoot.resolve(dartFile(type.type())), dartEnum(type));
            }
        }

        for (var client : config.java().entrySet()) {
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
            for (var type : contract.enums()) {
                put(files, sources.resolve(javaFile(base, type.type())), javaEnum(base, type));
            }
        }
        return new GeneratedFiles("GenerateViewContract", config.base(), files, roots);
    }

    private static void put(Map<Path, String> files, Path path, String content) {
        if (files.put(path, content) != null) {
            throw new IllegalStateException("Two units write " + path);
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

    private Contract contract() {
        var model = new ViewContractModel(new SourceDocs(config.sources().stream().map(config.base()::resolve).toList()));
        // the framework's dialogs carry the application's messages
        if (config.dialogMessage() != null) {
            model.bind(ConfirmScope.class.getTypeParameters()[0], config.dialogMessage());
            model.bind(AlertScope.class.getTypeParameters()[0], config.dialogMessage());
        }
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
                        model.paramsOf(field, declared.params(), declared.ciphered()), declared.silent(), false, false));
            }
            for (var declared : DeclaredEvents.fieldsOf(type)) {
                var field = fieldOf(type, declared.field());
                events.add(new EventContract(declared.field(), declared.code(),
                        model.docOf(field.getDeclaringClass(), field.getName()),
                        List.of(model.fieldParamOf(field, declared.name(), declared.ciphered())), declared.live(),
                        !declared.live(), true));
            }
            // the events by code, the live fields among them; then the fields kept for the next event, as declared
            events.sort(Comparator.comparing(EventContract::keeps)
                    .thenComparingInt(event -> event.keeps() ? 0 : event.code()));
            out.add(new ScopeContract(type, classId, model.docOf(type), List.copyOf(events), model.stateOf(type)));
        }
        out.sort(Comparator.comparing((ScopeContract s) -> s.type().getName()));
        requireOwnClassIds(out);
        var structs = new ArrayList<>(model.structs.values());
        structs.sort(Comparator.comparing((Struct s) -> s.type().getName()));
        var enums = new ArrayList<>(model.enums.values());
        enums.sort(Comparator.comparing((EnumType e) -> e.type().getName()));
        return new Contract(List.copyOf(out), List.copyOf(structs), List.copyOf(enums));
    }

    /**
     * Two classes that would write one file, or two scopes of one file with one name, fail here: a structure goes to a
     * file of its own, by its simple name, in its package, nested in a class or not.
     */
    private void checkFileNames(Contract contract) {
        var files = new HashMap<String, String>();
        for (var top : contract.units().keySet()) {
            claim(files, top.getPackageName() + "/" + top.getSimpleName(), top.getName());
        }
        for (var struct : contract.structs()) {
            claim(files, struct.type().getPackageName() + "/" + struct.name(), struct.type().getName());
        }
        for (var type : contract.enums()) {
            claim(files, type.type().getPackageName() + "/" + type.name(), type.type().getName());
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
    List<String> folders(Class<?> type) {
        var pkg = type.getPackageName();
        String rel;
        if (pkg.equals(appPackage)) {
            rel = "";
        } else if (pkg.startsWith(appPackage + ".")) {
            rel = pkg.substring(appPackage.length() + 1);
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

    private List<String> scopesWithoutClassId() {
        var out = new ArrayList<String>();
        for (var type : scopeClasses()) {
            if (!Modifier.isAbstract(type.getModifiers()) && classIdOf(type) == null) {
                out.add(type.getName());
            }
        }
        return out;
    }

    /** Every scope class compiled with the presentation, nested ones included, and the framework's scopes. */
    @SuppressWarnings("unchecked")
    private List<Class<? extends Scope>> scopeClasses() {
        var out = new ArrayList<Class<? extends Scope>>(config.frameworkScopes());
        var loader = config.classLoader();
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

    /** The classes under the presentation's root package, in every folder or jar of the loader that holds it. */
    private List<String> classNames() {
        var prefix = appPackage.replace('.', '/');
        var out = new TreeSet<String>();
        try {
            for (URL url : Collections.list(config.classLoader().getResources(prefix))) {
                if (url.getProtocol().equals("jar")) {
                    var jar = url.toString();
                    try (var fs = FileSystems.newFileSystem(URI.create(jar.substring(0, jar.indexOf("!/"))), Map.of())) {
                        out.addAll(classNamesIn(fs.getPath("/"), prefix));
                    }
                } else {
                    var folder = Path.of(url.toURI());
                    var root = folder;
                    for (int i = 0; i < prefix.split("/").length; i++) {
                        root = root.getParent();
                    }
                    out.addAll(classNamesIn(root, prefix));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
        if (out.isEmpty()) {
            throw new IllegalStateException("No class of the presentation under " + appPackage + " on the classpath");
        }
        return List.copyOf(out);
    }

    private static List<String> classNamesIn(Path root, String prefix) throws IOException {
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
    private final class LocalNames {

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
            case EnumRef enumType -> out.add(enumType.javaName());
            case SortOf sort -> out.add(sort.field().javaName());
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

    private Class<?> classOf(String javaName) {
        try {
            return Class.forName(javaName, false, config.classLoader());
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

    Path tsFile(Class<?> type) {
        return join(folders(type), type.getSimpleName() + ".ts");
    }

    private Path tsIdsFile(Class<?> top) {
        return join(folders(top), top.getSimpleName() + ".id.ts");
    }

    /** The class ids of a unit's scopes, a constant each, in a file that imports nothing: a bundle keeps those it names. */
    private static String typeScriptIds(List<ScopeContract> scopes) {
        var out = new StringBuilder();
        out.append("// ").append(GENERATED).append("\n");
        for (var scope : scopes) {
            out.append("\n/** The CLASS_ID of ").append(scope.name())
                    .append(": what its view is registered under, without its emitter. */\n");
            out.append("export const ").append(scope.idName()).append(" = \"").append(scope.classId()).append("\"\n");
        }
        return out.toString();
    }

    String typeScriptUnit(Class<?> top, List<ScopeContract> scopes) {
        var names = new LocalNames(declaredNames(scopes, "bridge"));
        refsOfUnit(scopes).forEach(names::of);
        var out = new StringBuilder();
        out.append("// ").append(GENERATED).append("\n");
        if (scopes.stream().anyMatch(scope -> !scope.events().isEmpty())) {
            out.append("import bridge from \"").append(config.bridgeImport()).append("\"\n");
        }
        tsImports(out, folders(top), names.imports(null));
        var iso = new java.util.TreeSet<String>();
        for (var scope : scopes) {
            scope.state().forEach(field -> isoOf(field.type(), iso));
            scope.events().forEach(event -> event.values().forEach(value -> isoOf(value.type(), iso)));
        }
        tsIsoImport(out, folders(top), iso);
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
                            .append(tsParamType(value.type(), names));
                    first = false;
                }
                out.append("): void => {\n");
                out.append("    const { vsid } = this.view\n");
                for (var value : event.values()) {
                    if (event.isField()) {
                        // a field's writer keeps the view's state of it too
                        out.append("    bridge.setField(vsid, \"").append(value.name()).append("\", ")
                                .append(tsFormValue(value.type(), value.argument())).append(")\n");
                        continue;
                    }
                    out.append("    bridge.").append(value.ciphered() ? "setSecretFormField" : "setFormField")
                            .append("(vsid, \"").append(value.name()).append("\", ")
                            .append(tsFormValue(value.type(), value.argument())).append(")\n");
                }
                if (!event.keeps()) {
                    out.append("    bridge.").append(event.silent() ? "submitSilent" : "submit").append("(vsid, ")
                            .append(event.code()).append(")\n");
                }
                out.append("  }\n");
            }
            out.append("}\n");
        }
        return out.toString();
    }

    String typeScriptStruct(Struct struct) {
        var names = new LocalNames(List.of(struct.name())).self(struct);
        refsOf(struct.fields()).forEach(names::of);
        var out = new StringBuilder();
        out.append("// ").append(GENERATED).append("\n");
        tsImports(out, folders(struct.type()), names.imports(struct.type().getName()));
        var iso = new java.util.TreeSet<String>();
        struct.fields().forEach(field -> isoOf(field.type(), iso));
        tsIsoImport(out, folders(struct.type()), iso);
        out.append("\n");
        tsDoc(out, "", struct.doc());
        out.append("export type ").append(struct.name()).append(" = {\n");
        tsFields(out, struct.fields(), names);
        out.append("}\n");
        return out.toString();
    }

    String typeScriptEnum(EnumType type) {
        var out = new StringBuilder();
        out.append("// ").append(GENERATED).append("\n\n");
        tsDoc(out, "", type.doc());
        out.append("export const ").append(type.name()).append(" = {\n");
        for (var constant : type.constants()) {
            tsDoc(out, "  ", constant.doc());
            out.append("  ").append(constant.name()).append(": \"").append(constant.name()).append("\",\n");
        }
        out.append("} as const\n");
        out.append("export type ").append(type.name()).append(" = (typeof ").append(type.name()).append(")[keyof typeof ")
                .append(type.name()).append("]\n");
        return out.toString();
    }

    /** The import of the ISO types the file refers to, from {@code iso.ts} at the root. */
    private static void tsIsoImport(StringBuilder out, List<String> from, Set<String> iso) {
        if (!iso.isEmpty()) {
            out.append("import type { ").append(String.join(", ", iso)).append(" } from \"")
                    .append(relative(from, List.of(), "iso")).append("\"\n");
        }
    }

    private void tsImports(StringBuilder out, List<String> from, Map<String, String> imports) {
        for (var ref : imports.entrySet()) {
            var type = classOf(ref.getKey());
            var simple = type.getSimpleName();
            var local = ref.getValue();
            out.append("import type { ").append(simple).append(local.equals(simple) ? "" : " as " + local)
                    .append(" } from \"").append(relative(from, folders(type), simple)).append("\"\n");
        }
    }

    private void tsFields(StringBuilder out, List<WireField> fields, LocalNames names) {
        for (var field : fields) {
            tsDoc(out, "  ", field.doc());
            out.append("  ").append(field.name()).append(field.always() ? ": " : "?: ")
                    .append(tsType(field.type(), names)).append("\n");
        }
    }

    /** An event value's type: a file the user chose is the browser's own; an enum's may be none. */
    private String tsParamType(WireType type, LocalNames names) {
        if (type instanceof EnumRef || isIso(type)) {
            return tsType(type, names) + " | null";
        }
        if (type instanceof FileRef) {
            return "File";
        }
        if (type instanceof ListOf list && list.item() instanceof FileRef) {
            return "ArrayLike<File> | Iterable<File>";
        }
        return tsType(type, names);
    }

    /** What an event puts in the form data: the files the user chose go as what the bridge, which keeps them, tells. */
    private static String tsFormValue(WireType type, String argument) {
        if (type instanceof SortOf) {
            return "(" + argument + ".descending ? " + argument + ".field + \":desc\" : " + argument + ".field)";
        }
        if (type instanceof ListOf list && list.item() instanceof SortOf) {
            return argument + ".map((t) => (t.descending ? t.field + \":desc\" : t.field)).join(\",\")";
        }
        if (type instanceof FileRef) {
            return "bridge.chooseFiles([" + argument + "])";
        }
        if (type instanceof ListOf list && list.item() instanceof FileRef) {
            return "bridge.chooseFiles(" + argument + ")";
        }
        return argument;
    }

    private String tsType(WireType type, LocalNames names) {
        return switch (type) {
            case Scalar scalar -> switch (scalar.kind()) {
                case BOOLEAN -> "boolean";
                case INT, LONG, DOUBLE -> "number";
                case STRING -> "string";
                case DATE -> "IsoDate";
                case DATE_TIME -> "IsoDateTime";
                case TIME -> "IsoTime";
            };
            case ListOf list -> {
                var item = tsType(list.item(), names);
                yield item.matches("\\w+") ? item + "[]" : "Array<" + item + ">";
            }
            case MapOf map -> "Record<string, " + tsType(map.value(), names) + ">";
            case StructRef struct -> names.of(struct.javaName());
            case EnumRef enumType -> names.of(enumType.javaName());
            case SortOf sort -> "{ field: " + names.of(sort.field().javaName()) + "; descending: boolean }";
            default -> "unknown";
        };
    }

    private void tsDoc(StringBuilder out, String indent, String doc) {
        if (doc != null) {
            out.append(indent).append("/** ").append(doc).append(" */\n");
        }
    }

    // :: Dart

    Path dartFile(Class<?> type) {
        return join(folders(type), snake(type.getSimpleName()) + ".dart");
    }

    String dartWire() {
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

                /// A term of a list's order: a field the list orders by, ascending or descending.
                final class SortTerm<F extends Enum> {
                  const SortTerm(this.field, {this.descending = false});

                  /// The field.
                  final F field;

                  /// From the largest, the latest, Z to A.
                  final bool descending;

                  @override
                  bool operator ==(Object other) =>
                      other is SortTerm && other.field == field && other.descending == descending;

                  @override
                  int get hashCode => Object.hash(field, descending);
                }

                SortTerm<F>? wireSortTerm<F extends Enum>(Object? v, F? Function(Object?) field) {
                  if (v is! Map) return null;
                  final f = field(v['field']);
                  return f == null ? null : SortTerm(f, descending: v['descending'] == true);
                }

                /// What an event sends for a list's order: each term by its field's wire name, comma-separated.
                String wireSortText<F extends Enum>(List<SortTerm<F>> terms, String Function(F) name) =>
                    [for (final t in terms) t.descending ? '${name(t.field)}:desc' : name(t.field)].join(',');

                /// A day, ISO 8601: `2026-12-29`.
                extension type const IsoDate._(String text) implements String {
                  /// The day a text names, or null for one that is no real day (`2026-13-45`).
                  static IsoDate? of(Object? v) {
                    final day = v is String ? _isoDay(v) : null;
                    return day == null ? null : IsoDate._(day);
                  }
                }

                /// A moment of a day, with its seconds: `2026-12-29T09:30:00`.
                extension type const IsoDateTime._(String text) implements String {
                  /// The moment a text names, its seconds optional (`2026-12-29T09:30`), or null for one that is none.
                  static IsoDateTime? of(Object? v) {
                    if (v is! String) return null;
                    final at = v.indexOf('T');
                    if (at < 0) return null;
                    final day = _isoDay(v.substring(0, at));
                    final time = _isoTime(v.substring(at + 1));
                    return day == null || time == null ? null : IsoDateTime._('${day}T$time');
                  }
                }

                /// A time of day, with its seconds: `09:30:00`.
                extension type const IsoTime._(String text) implements String {
                  /// The time a text names, its seconds optional (`09:30`), or null for one that is no time.
                  static IsoTime? of(Object? v) {
                    final time = v is String ? _isoTime(v) : null;
                    return time == null ? null : IsoTime._(time);
                  }
                }

                String? _isoDay(String text) {
                  final m = RegExp(r'^(\\d{4})-(\\d{2})-(\\d{2})$').firstMatch(text);
                  if (m == null) return null;
                  final y = int.parse(m[1]!), mo = int.parse(m[2]!), d = int.parse(m[3]!);
                  final day = DateTime.utc(y, mo, d);
                  return day.year == y && day.month == mo && day.day == d ? text : null;
                }

                String? _isoTime(String text) {
                  final m = RegExp(r'^(\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.(\\d{1,9}))?)?$').firstMatch(text);
                  if (m == null) return null;
                  final h = int.parse(m[1]!), mi = int.parse(m[2]!), s = int.parse(m[3] ?? '0');
                  if (h > 23 || mi > 59 || s > 59) return null;
                  final fraction = (m[4] ?? '').replaceFirst(RegExp(r'0+$'), '');
                  return '${m[1]}:${m[2]}:${m[3] ?? '00'}${fraction.isEmpty ? '' : '.$fraction'}';
                }
                """;
    }

    /** The ISO types of the TypeScript contract, written at its root: a branded string each, and how to make one. */
    String typeScriptIso() {
        return "// " + GENERATED + "\n" + """
                // A day, a moment and a time as the scopes carry them: ISO 8601, the seconds always written.

                /** A day, ISO 8601: `2026-12-29`. */
                export type IsoDate = string & { readonly __iso: "date" }

                /** A moment of a day, with its seconds: `2026-12-29T09:30:00`. */
                export type IsoDateTime = string & { readonly __iso: "dateTime" }

                /** A time of day, with its seconds: `09:30:00`. */
                export type IsoTime = string & { readonly __iso: "time" }

                export const IsoDate = {
                  /** The day a text names (an `<input type="date">`'s), or null for one that is no real day. */
                  of(text: string | null | undefined): IsoDate | null {
                    return text == null ? null : (isoDay(text) as IsoDate | null)
                  },
                }

                export const IsoDateTime = {
                  /** The moment a text names, its seconds optional (an `<input type="datetime-local">`'s), or null. */
                  of(text: string | null | undefined): IsoDateTime | null {
                    if (text == null) return null
                    const at = text.indexOf("T")
                    if (at < 0) return null
                    const day = isoDay(text.substring(0, at))
                    const time = isoTime(text.substring(at + 1))
                    return day == null || time == null ? null : (`${day}T${time}` as IsoDateTime)
                  },
                }

                export const IsoTime = {
                  /** The time a text names, its seconds optional (an `<input type="time">`'s), or null. */
                  of(text: string | null | undefined): IsoTime | null {
                    return text == null ? null : (isoTime(text) as IsoTime | null)
                  },
                }

                function isoDay(text: string): string | null {
                  const m = /^(\\d{4})-(\\d{2})-(\\d{2})$/.exec(text)
                  if (!m) return null
                  const y = Number(m[1]), mo = Number(m[2]), d = Number(m[3])
                  const day = new Date(Date.UTC(y, mo - 1, d))
                  day.setUTCFullYear(y)
                  return day.getUTCFullYear() === y && day.getUTCMonth() === mo - 1 && day.getUTCDate() === d ? text : null
                }

                function isoTime(text: string): string | null {
                  const m = /^(\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.(\\d{1,9}))?)?$/.exec(text)
                  if (!m) return null
                  if (Number(m[1]) > 23 || Number(m[2]) > 59 || Number(m[3] ?? "0") > 59) return null
                  const fraction = (m[4] ?? "").replace(/0+$/, "")
                  return `${m[1]}:${m[2]}:${m[3] ?? "00"}${fraction ? "." + fraction : ""}`
                }
                """;
    }

    String dartUnit(Class<?> top, List<ScopeContract> scopes) {
        var names = new LocalNames(declaredNames(scopes));
        refsOfUnit(scopes).forEach(names::of);
        var out = new StringBuilder();
        out.append("// ").append(GENERATED).append("\n");
        out.append("import '").append(config.dartBridgeImport()).append("';\n\n");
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
                    if (event.isField()) {
                        out.append("    view.setField('").append(value.name()).append("', ")
                                .append(dartFormValue(value.type(), value.argument())).append(");\n");
                        continue;
                    }
                    out.append("    view.").append(value.ciphered() ? "setSecretFormField" : "setFormField")
                            .append("('").append(value.name()).append("', ")
                            .append(dartFormValue(value.type(), value.argument())).append(");\n");
                }
                if (!event.keeps()) {
                    out.append("    view.").append(event.silent() ? "submitSilent" : "submit").append('(')
                            .append(event.code()).append(");\n");
                }
                out.append("  }\n");
            }
            out.append("}\n");
        }
        return withoutUnusedWire(out.toString());
    }

    String dartStruct(Struct struct) {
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

    String dartEnum(EnumType type) {
        var out = new StringBuilder();
        out.append("// ").append(GENERATED).append("\n\n");
        dartDoc(out, "", type.doc());
        out.append("enum ").append(type.name()).append(" {\n");
        var taken = new HashMap<String, String>();
        for (int i = 0; i < type.constants().size(); i++) {
            var constant = type.constants().get(i);
            var name = dartConstant(constant.name());
            var other = taken.put(name, constant.name());
            if (other != null) {
                throw new IllegalStateException(type.type().getName() + "." + other + " and " + constant.name()
                        + " would both be " + name + " in Dart: rename one");
            }
            dartDoc(out, "  ", constant.doc());
            out.append("  ").append(name).append("('").append(constant.name()).append("')")
                    .append(i + 1 < type.constants().size() ? ",\n" : ";\n");
        }
        out.append("\n  const ").append(type.name()).append("(this.wire);\n\n");
        out.append("  /// The name the wire carries.\n");
        out.append("  final String wire;\n\n");
        out.append("  /// The constant the wire names; null for any other value.\n");
        out.append("  static ").append(type.name()).append("? of(Object? raw) {\n");
        out.append("    for (final value in values) {\n");
        out.append("      if (value.wire == raw) {\n");
        out.append("        return value;\n");
        out.append("      }\n");
        out.append("    }\n");
        out.append("    return null;\n");
        out.append("  }\n");
        out.append("}\n");
        return out.toString();
    }

    private static final Set<String> DART_TAKEN = Set.of("abstract", "as", "assert", "async", "await", "base",
            "break", "case", "catch", "class", "const", "continue", "covariant", "default", "deferred", "do", "dynamic",
            "else", "enum", "export", "extends", "extension", "external", "factory", "false", "final", "finally", "for",
            "function", "get", "hide", "if", "implements", "import", "in", "interface", "is", "late", "library",
            "mixin", "new", "null", "of", "on", "operator", "part", "required", "rethrow", "return", "sealed", "set",
            "show", "static", "super", "switch", "sync", "this", "throw", "true", "try", "type", "typedef", "var",
            "void", "when", "while", "with", "yield", "values", "index", "name", "wire", "hashCode", "runtimeType",
            "toString", "noSuchMethod");

    /** A Dart enum constant's name: {@code IN_PROGRESS} → {@code inProgress}; one Dart keeps gets {@code Value}. */
    static String dartConstant(String name) {
        var out = new StringBuilder();
        var upper = name.equals(name.toUpperCase());
        var parts = upper ? name.toLowerCase().split("_+") : new String[] { name };
        for (var part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            out.append(out.isEmpty() ? Character.toLowerCase(part.charAt(0)) : Character.toUpperCase(part.charAt(0)))
                    .append(part.substring(1));
        }
        var camel = out.toString();
        return DART_TAKEN.contains(camel) ? camel + "Value" : camel;
    }

    /** Leaves out the import of {@code wire.dart} from a Dart file that reads nothing through it. */
    private String withoutUnusedWire(String dart) {
        var lines = dart.split("\n", -1);
        var body = new StringBuilder();
        for (var line : lines) {
            if (!line.startsWith("import ")) {
                body.append(line).append('\n');
            }
        }
        if (Pattern.compile("\\bwire[A-Z]|\\bIso(Date|DateTime|Time)\\b").matcher(body).find()) {
            return dart;
        }
        return Pattern.compile("(?m)^import '[^']*wire\\.dart';\n").matcher(dart).replaceFirst("");
    }

    private void dartImports(StringBuilder out, List<String> from, Map<String, String> imports) {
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
    private String dartRef(String javaName, LocalNames names) {
        var local = names.of(javaName);
        var simple = classOf(javaName).getSimpleName();
        return local.equals(simple) ? simple : dartPrefix(local) + "." + simple;
    }

    private String dartPrefix(String local) {
        return "p" + local;
    }

    private void dartGetters(StringBuilder out, List<WireField> fields, LocalNames names) {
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
                    case STRING, DATE, DATE_TIME, TIME -> "''";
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
    private String dartName(String name) {
        return switch (name) {
            case "hashCode", "runtimeType", "toString", "json", "noSuchMethod" -> name + "_";
            default -> name;
        };
    }

    private String dartRead(WireType type, String expr, LocalNames names) {
        return switch (type) {
            case Scalar scalar -> switch (scalar.kind()) {
                case BOOLEAN -> "wireBool(" + expr + ")";
                case INT, LONG -> "wireInt(" + expr + ")";
                case DOUBLE -> "wireDouble(" + expr + ")";
                case STRING -> "wireString(" + expr + ")";
                case DATE -> "IsoDate.of(" + expr + ")";
                case DATE_TIME -> "IsoDateTime.of(" + expr + ")";
                case TIME -> "IsoTime.of(" + expr + ")";
            };
            case ListOf list -> "wireList(" + expr + ", (e) => " + dartRead(list.item(), "e", names) + ")";
            case MapOf map -> "wireMap(" + expr + ", (e) => " + dartRead(map.value(), "e", names) + ")";
            case StructRef struct -> dartRef(struct.javaName(), names) + ".of(" + expr + ")";
            case EnumRef enumType -> dartRef(enumType.javaName(), names) + ".of(" + expr + ")";
            case SortOf sort -> "wireSortTerm(" + expr + ", " + dartRef(sort.field().javaName(), names) + ".of)";
            default -> expr;
        };
    }

    private String dartType(WireType type, LocalNames names) {
        return switch (type) {
            case Scalar scalar -> switch (scalar.kind()) {
                case BOOLEAN -> "bool";
                case INT, LONG -> "int";
                case DOUBLE -> "double";
                case STRING -> "String";
                case DATE -> "IsoDate";
                case DATE_TIME -> "IsoDateTime";
                case TIME -> "IsoTime";
            };
            case ListOf list -> "List<" + dartType(list.item(), names) + ">";
            case MapOf map -> "Map<String, " + dartType(map.value(), names) + ">";
            case StructRef struct -> dartRef(struct.javaName(), names);
            case EnumRef enumType -> dartRef(enumType.javaName(), names);
            case SortOf sort -> "SortTerm<" + dartRef(sort.field().javaName(), names) + ">";
            default -> "Object";
        };
    }

    /** What an event puts in the form data: the files the user chose go as what the bridge, which keeps them, tells. */
    private static String dartFormValue(WireType type, String argument) {
        if (type instanceof SortOf) {
            return "wireSortText([" + argument + "], (f) => f.wire)";
        }
        if (type instanceof ListOf list && list.item() instanceof SortOf) {
            return "wireSortText(" + argument + ", (f) => f.wire)";
        }
        if (type instanceof EnumRef) {
            return argument + "?.wire";
        }
        if (type instanceof ListOf list && list.item() instanceof EnumRef) {
            return "[for (final e in " + argument + ") e.wire]";
        }
        if (type instanceof FileRef) {
            return "view.chooseFiles([" + argument + "])";
        }
        if (type instanceof ListOf list && list.item() instanceof FileRef) {
            return "view.chooseFiles(" + argument + ")";
        }
        return argument;
    }

    private String dartParamType(WireType type, LocalNames names) {
        if (type instanceof FileRef) {
            return "ClientFile";
        }
        if (type instanceof ListOf list && list.item() instanceof FileRef) {
            return "List<ClientFile>";
        }
        var base = dartType(type, names);
        return base.equals("Object") || type instanceof EnumRef || isIso(type) ? base + "?" : base;
    }

    /** Whether the type is a day, a moment or a time: an ISO text, which an event may send as none. */
    private static boolean isIso(WireType type) {
        return type instanceof Scalar scalar
                && (scalar.kind() == Kind.DATE || scalar.kind() == Kind.DATE_TIME || scalar.kind() == Kind.TIME);
    }

    /** The ISO types a file refers to ({@code IsoDate}, {@code IsoDateTime}, {@code IsoTime}), in their order. */
    private static void isoOf(WireType type, Set<String> out) {
        switch (type) {
            case Scalar scalar when scalar.kind() == Kind.DATE -> out.add("IsoDate");
            case Scalar scalar when scalar.kind() == Kind.DATE_TIME -> out.add("IsoDateTime");
            case Scalar scalar when scalar.kind() == Kind.TIME -> out.add("IsoTime");
            case ListOf list -> isoOf(list.item(), out);
            case MapOf map -> isoOf(map.value(), out);
            default -> {
                // no ISO type
            }
        }
    }

    /** A Dart comment is Markdown, which takes {@code <id>} for a tag. */
    private void dartDoc(StringBuilder out, String indent, String doc) {
        if (doc != null) {
            out.append(indent).append("/// ").append(doc.replace("<", "&lt;")).append("\n");
        }
    }

    // :: Java

    String javaPackage(String base, Class<?> type) {
        var folders = folders(type);
        return folders.isEmpty() ? base : base + "." + String.join(".", folders);
    }

    String javaClass(Class<?> type) {
        return type.getSimpleName() + "Contract";
    }

    Path javaFile(String base, Class<?> type) {
        return Path.of(javaPackage(base, type).replace('.', '/'), javaClass(type) + ".java");
    }

    String javaRuntime(String base) {
        return "package " + base + ";\n\n" + """
                import java.util.ArrayList;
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

                        /**
                         * Keeps form data for the page's next event, of any of its views, with no message of its own:
                         * what the user types in a field that goes with the next event.
                         */
                        void keep(Map<String, Object> form);

                        /**
                         * Holds what the user typed in a field of the form as the view's scope's value of it
                         * ({@code null} none), with no redraw: the component shows it already, and a value the host
                         * writes back that differs from it is a change.
                         */
                        void state(String field, Object value);

                        /** What goes in the form data for a text the client ciphers with the key of its connection. */
                        Object secret(String clearText);

                        /**
                         * Keeps the files the user chose, of the client's own kind (a path, a browser's file), until
                         * the host reads them, and tells what an event sends of each: its id, name, size and type.
                         */
                        List<Map<String, Object>> chooseFiles(List<?> files);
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

                        /** A value of a structure the wire carries, by its name; {@code null} when it is no structure. */
                        public static Object field(Object v, String name) {
                            return v instanceof Map ? ((Map<?, ?>) v).get(name) : null;
                        }

                        /** What an event sends for a list's order: each term by its field's name, comma-separated. */
                        public static String sortText(List<? extends SortTerm<?>> terms) {
                            if (terms == null) {
                                return null;
                            }
                            StringBuilder out = new StringBuilder();
                            for (SortTerm<?> term : terms) {
                                if (out.length() > 0) {
                                    out.append(',');
                                }
                                out.append(term.field.name()).append(term.descending ? ":desc" : "");
                            }
                            return out.toString();
                        }

                        /** What an event sends for a list of an enum's constants: their names. */
                        public static List<String> names(List<? extends Enum<?>> constants) {
                            if (constants == null) {
                                return null;
                            }
                            List<String> out = new ArrayList<String>(constants.size());
                            for (Enum<?> constant : constants) {
                                out.add(constant.name());
                            }
                            return out;
                        }

                        private Wire() {
                        }
                    }

                    /** A term of a list's order: a field the list orders by, ascending or descending. */
                    public static final class SortTerm<F extends Enum<F>> {

                        /** The field. */
                        public final F field;

                        /** From the largest, the latest, Z to A. */
                        public final boolean descending;

                        public SortTerm(F field, boolean descending) {
                            if (field == null) {
                                throw new NullPointerException("field");
                            }
                            this.field = field;
                            this.descending = descending;
                        }

                        /** The term the wire carries; {@code null} when its field is none the enum has. */
                        public static <F extends Enum<F>> SortTerm<F> of(F field, Object descending) {
                            return field == null ? null : new SortTerm<F>(field, Boolean.TRUE.equals(descending));
                        }

                        @Override
                        public boolean equals(Object other) {
                            return other instanceof SortTerm && ((SortTerm<?>) other).field == field
                                    && ((SortTerm<?>) other).descending == descending;
                        }

                        @Override
                        public int hashCode() {
                            return field.hashCode() * 31 + (descending ? 1 : 0);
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
    private Map<String, String> javaNames(String base, String pkg, Set<String> refs, Set<String> declared,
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

    String javaUnit(String base, Class<?> top, List<ScopeContract> scopes) {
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

    private void javaScopeMembers(StringBuilder out, ScopeContract scope, Map<String, String> names) {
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
                out.append(first ? "" : ", ").append(javaParamType(value.type(), names)).append(' ')
                        .append(value.argument());
                first = false;
            }
            out.append(") {\n");
            out.append(indent).append("    Map<String, Object> form = new HashMap<String, Object>();\n");
            for (var value : event.values()) {
                out.append(indent).append("    form.put(\"").append(value.name()).append("\", ")
                        .append(value.ciphered() ? "sink.secret(" + value.argument() + ")"
                                : javaFormValue(value.type(), value.argument()))
                        .append(");\n");
            }
            if (event.isField()) {
                var value = event.values().get(0);
                out.append(indent).append("    sink.state(\"").append(value.name()).append("\", form.get(\"")
                        .append(value.name()).append("\"));\n");
            }
            if (event.keeps()) {
                out.append(indent).append("    sink.keep(form);\n");
            } else {
                out.append(indent).append("    sink.").append(event.silent() ? "sendSilent" : "send").append('(')
                        .append(event.code()).append(", form);\n");
            }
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

    String javaStruct(String base, Struct struct) {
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

    String javaEnum(String base, EnumType type) {
        var self = javaClass(type.type());
        var out = new StringBuilder();
        out.append("package ").append(javaPackage(base, type.type())).append(";\n\n");
        javaDoc(out, "", type.doc() != null ? type.doc() + " " + GENERATED : GENERATED);
        out.append("public enum ").append(self).append(" {\n");
        for (int i = 0; i < type.constants().size(); i++) {
            var constant = type.constants().get(i);
            out.append(i > 0 && constant.doc() != null ? "\n" : "");
            javaDoc(out, "    ", constant.doc());
            out.append("    ").append(constant.name()).append(i + 1 < type.constants().size() ? ",\n" : ";\n");
        }
        out.append("\n    /** The constant the wire names; {@code null} for any other value. */\n");
        out.append("    public static ").append(self).append(" of(Object raw) {\n");
        out.append("        for (").append(self).append(" value : values()) {\n");
        out.append("            if (value.name().equals(raw)) {\n");
        out.append("                return value;\n");
        out.append("            }\n");
        out.append("        }\n");
        out.append("        return null;\n");
        out.append("    }\n");
        out.append("}\n");
        return out.toString();
    }

    private void javaImports(StringBuilder out, Set<String> imports) {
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

    private void javaGetters(StringBuilder out, String indent, List<WireField> fields,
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
                    case STRING, DATE, DATE_TIME, TIME -> "String";
                };
                var fallback = switch (scalar.kind()) {
                    case BOOLEAN -> "false";
                    case INT -> "0";
                    case LONG -> "0L";
                    case DOUBLE -> "0.0";
                    case STRING, DATE, DATE_TIME, TIME -> "\"\"";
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

    private String javaRead(WireType type, String expr, Map<String, String> names) {
        return switch (type) {
            case Scalar scalar -> switch (scalar.kind()) {
                case BOOLEAN -> "ViewContract.Wire.bool(" + expr + ")";
                case INT -> "ViewContract.Wire.integer(" + expr + ")";
                case LONG -> "ViewContract.Wire.longValue(" + expr + ")";
                case DOUBLE -> "ViewContract.Wire.doubleValue(" + expr + ")";
                case STRING, DATE, DATE_TIME, TIME -> "ViewContract.Wire.string(" + expr + ")";
            };
            case StructRef struct -> names.get(struct.javaName()) + ".of(" + expr + ")";
            case EnumRef enumType -> names.get(enumType.javaName()) + ".of(" + expr + ")";
            case SortOf sort -> "ViewContract.SortTerm.of(" + names.get(sort.field().javaName())
                    + ".of(ViewContract.Wire.field(" + expr + ", \"field\")), ViewContract.Wire.field(" + expr
                    + ", \"descending\"))";
            // A list or a map inside a list or a map goes as the wire carries it
            case ListOf list -> "ViewContract.Wire.list(" + expr + ")";
            case MapOf map -> "ViewContract.Wire.object(" + expr + ")";
            default -> expr;
        };
    }

    /** An event value's type: a file the user chose is the client's own kind (a path, a browser's file). */
    private String javaParamType(WireType type, Map<String, String> names) {
        if (type instanceof FileRef) {
            return "Object";
        }
        if (type instanceof ListOf list && list.item() instanceof FileRef) {
            return "List<?>";
        }
        return javaType(type, names);
    }

    /** What an event puts in the form data: the files the user chose go as what the sink, which keeps them, tells. */
    private static String javaFormValue(WireType type, String argument) {
        if (type instanceof SortOf) {
            return "ViewContract.Wire.sortText(java.util.Collections.singletonList(" + argument + "))";
        }
        if (type instanceof ListOf list && list.item() instanceof SortOf) {
            return "ViewContract.Wire.sortText(" + argument + ")";
        }
        if (type instanceof EnumRef) {
            return argument + " != null ? " + argument + ".name() : null";
        }
        if (type instanceof ListOf list && list.item() instanceof EnumRef) {
            return "ViewContract.Wire.names(" + argument + ")";
        }
        if (type instanceof FileRef) {
            return "sink.chooseFiles(java.util.Collections.singletonList(" + argument + "))";
        }
        if (type instanceof ListOf list && list.item() instanceof FileRef) {
            return "sink.chooseFiles(" + argument + ")";
        }
        return argument;
    }

    private String javaType(WireType type, Map<String, String> names) {
        return switch (type) {
            case Scalar scalar -> switch (scalar.kind()) {
                case BOOLEAN -> "Boolean";
                case INT -> "Integer";
                case LONG -> "Long";
                case DOUBLE -> "Double";
                case STRING, DATE, DATE_TIME, TIME -> "String";
            };
            case StructRef struct -> names.get(struct.javaName());
            case EnumRef enumType -> names.get(enumType.javaName());
            case SortOf sort -> "ViewContract.SortTerm<" + names.get(sort.field().javaName()) + ">";
            case ListOf list -> list.item() instanceof ListOf || list.item() instanceof MapOf ? "List<?>"
                    : "List<" + javaType(list.item(), names) + ">";
            case MapOf map -> map.value() instanceof ListOf || map.value() instanceof MapOf ? "Map<String, Object>"
                    : "Map<String, " + javaType(map.value(), names) + ">";
            default -> "Object";
        };
    }

    /** A javadoc is HTML: an {@code @} or a {@code <} of the text is none of its own. */
    private void javaDoc(StringBuilder out, String indent, String doc) {
        if (doc != null) {
            out.append(indent).append("/** ").append(doc.replace("@", "&#64;").replace("<", "&lt;")).append(" */\n");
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
}