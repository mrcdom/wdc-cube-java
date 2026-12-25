package br.com.wdc.framework.codegen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import br.com.wdc.framework.cube.CubeKeys;
import br.com.wdc.framework.cube.CubePlace;

/**
 * What a test checks of a presentation's keys classes ({@code XxxKeys}, each the only one that knows the names of its
 * place in the intent), found by their sources, since a scan of the classpath would not see the ones never loaded:
 *
 * <ul>
 * <li>each declares a {@code PREFIX} of two lowercase letters, its own, and every name of its tables ({@code P},
 * {@code A}) starts with it and is there once;</li>
 * <li>only a keys class reads or writes the intent by name, and only with the names of its tables;</li>
 * <li>each place is declared ({@code PLACE}) by one keys class, a child of the place of the keys class it extends (the
 * root's keys class extends {@code CubeKeys} itself), and the application's places are exactly those.</li>
 * </ul>
 *
 * <pre>
 * PlaceKeysCheck.assertSound(Path.of("../petshop.presentation/src/main/java"), PetShopApplication.PLACES);
 * </pre>
 */
public final class PlaceKeysCheck {

    /** A read or a write of the intent by name, and the name it gives. */
    private static final Pattern INTENT_BY_NAME = Pattern.compile(
            "\\.(?:get|set|remove)(Parameter|Attribute|Slot)\\w*\\(\\s*([^,)]*)");

    private PlaceKeysCheck() {
    }

    /** Fails, naming each problem, unless the keys classes under {@code sources} are sound for {@code places}. */
    public static void assertSound(Path sources, Collection<CubePlace> places) {
        var problems = problems(sources, places, Thread.currentThread()
                .getContextClassLoader());
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("\n", problems));
        }
    }

    /** What is wrong with the keys classes under {@code sources}, loaded with {@code loader}, one line each. */
    public static List<String> problems(Path sources, Collection<CubePlace> places, ClassLoader loader) {
        var out = new ArrayList<String>();
        var keysFiles = keysClasses(sources, loader);
        var keysClasses = List.copyOf(keysFiles.values());
        if (keysClasses.isEmpty()) {
            out.add("No keys class under " + sources.toAbsolutePath());
            return out;
        }
        prefixes(keysClasses, out);
        intentByName(sources, keysFiles.keySet(), out);
        tree(keysClasses, places, out);
        return out;
    }

    /** The keys classes by their source file. */
    private static Map<Path, Class<?>> keysClasses(Path sources, ClassLoader loader) {
        try (var files = Files.walk(sources)) {
            var out = new LinkedHashMap<Path, Class<?>>();
            for (var file : files.filter(PlaceKeysCheck::isKeysSource)
                    .sorted()
                    .toList()) {
                var name = sources.relativize(file)
                        .toString()
                        .replace('\\', '/')
                        .replace('/', '.')
                        .replace(".java", "");
                try {
                    var type = Class.forName(name, false, loader);
                    if (CubeKeys.class.isAssignableFrom(type)) {
                        out.put(file, type);
                    }
                } catch (ClassNotFoundException e) {
                    throw new IllegalStateException("Cannot load " + name, e);
                }
            }
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean isKeysSource(Path file) {
        return file.getFileName()
                .toString()
                .endsWith("Keys.java");
    }

    private static Object staticField(Class<?> type, String name) {
        try {
            var field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(null);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static void prefixes(List<Class<?>> keysClasses, List<String> out) {
        var prefixes = new LinkedHashMap<Class<?>, String>();
        var owners = new HashMap<String, Class<?>>();
        for (var type : keysClasses) {
            var prefix = staticField(type, "PREFIX");
            if (!(prefix instanceof String text) || !text.matches("[a-z]{2}")) {
                out.add(type.getSimpleName() + ": the PREFIX must be two lowercase letters, was " + prefix);
                continue;
            }
            prefixes.put(type, text);
            var other = owners.put(text, type);
            if (other != null) {
                out.add(type.getSimpleName() + " and " + other.getSimpleName() + " share the prefix " + text);
            }
        }
        for (var type : keysClasses) {
            var prefix = prefixes.get(type);
            for (var table : type.getDeclaredClasses()) {
                var seen = new HashMap<String, String>();
                for (var field : table.getDeclaredFields()) {
                    if (field.getType() != String.class || !Modifier.isStatic(field.getModifiers())) {
                        continue;
                    }
                    var name = (String) staticField(table, field.getName());
                    if (prefix != null && name != null && !name.startsWith(prefix + "-")) {
                        out.add(type.getSimpleName() + ": '" + name + "' does not start with its prefix");
                    }
                    var other = seen.put(name, field.getName());
                    if (other != null) {
                        out.add(type.getSimpleName() + "." + table.getSimpleName() + ": " + field.getName() + " and "
                                + other + " are both '" + name + "'");
                    }
                }
            }
        }
    }

    private static void intentByName(Path sources, Collection<Path> keysFiles, List<String> out) {
        try (var files = Files.walk(sources)) {
            for (var file : files.filter(f -> f.toString()
                    .endsWith(".java"))
                    .sorted()
                    .toList()) {
                var source = Files.readString(file);
                var keys = keysFiles.contains(file);
                var found = INTENT_BY_NAME.matcher(source);
                while (found.find()) {
                    var where = sources.relativize(file) + ": ." + found.group(0)
                            .trim()
                            .substring(1);
                    if (!keys) {
                        out.add(where + " — only a keys class reads or writes the intent by name");
                        continue;
                    }
                    var table = found.group(1)
                            .equals("Parameter") ? "P." : "A.";
                    if (!found.group(2)
                            .trim()
                            .matches(Pattern.quote(table) + "[A-Z][A-Z0-9_]*")) {
                        out.add(where + " — the name comes from its " + table.charAt(0) + " table");
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void tree(List<Class<?>> keysClasses, Collection<CubePlace> places, List<String> out) {
        var placeOf = new LinkedHashMap<Class<?>, CubePlace>();
        for (var type : keysClasses) {
            if (staticField(type, "PLACE") instanceof CubePlace place) {
                placeOf.put(type, place);
            } else {
                out.add(type.getSimpleName() + " declares no PLACE");
            }
        }
        if (placeOf.size() != new HashSet<>(placeOf.values()).size()) {
            out.add("A place is declared by more than one keys class: " + placeOf);
        }
        if (!new HashSet<>(places).equals(new HashSet<>(placeOf.values()))) {
            out.add("The application's places " + places + " are not those its keys classes declare " + placeOf.values());
        }
        for (Map.Entry<Class<?>, CubePlace> entry : placeOf.entrySet()) {
            var parentKeys = entry.getKey()
                    .getSuperclass();
            var expected = placeOf.get(parentKeys);
            if (expected == null && parentKeys != CubeKeys.class) {
                out.add(entry.getKey()
                        .getSimpleName() + " extends " + parentKeys.getSimpleName()
                        + ", which declares no place: a keys class extends the keys of its parent place, or CubeKeys");
            } else if (entry.getValue()
                    .getParent() != expected) {
                out.add(entry.getKey()
                        .getSimpleName() + ": its place must be a child of the place of the keys it extends");
            }
        }
    }
}
