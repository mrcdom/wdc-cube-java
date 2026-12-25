package br.com.wdc.framework.codegen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * What a generator makes: each file by its path from {@code base}, with its content, and the folders the generator
 * owns, where a file it does not make is left over and goes away.
 *
 * <p>
 * {@link #write()} writes the files that changed and deletes the ones left over; {@link #problems()} tells what is
 * missing, stale or left over, which an application's guard test checks in one line:
 * </p>
 *
 * <pre>
 * GenerateMessages.render(config).assertFresh();
 * </pre>
 */
public record GeneratedFiles(String generator, Path base, Map<Path, String> files, List<Path> roots) {

    public GeneratedFiles {
        base = base.toAbsolutePath()
                .normalize();
        files = Collections.unmodifiableMap(new LinkedHashMap<>(files));
        roots = List.copyOf(roots);
    }

    /** What {@link #write()} did. */
    public record Written(int files, int written, int deleted) {

        @Override
        public String toString() {
            return files + " files, " + written + " written, " + deleted + " deleted";
        }
    }

    /** Writes the files whose content changed, deletes those left over in the owned folders, and their empty folders. */
    public Written write() {
        int written = 0;
        for (var file : files.entrySet()) {
            var path = base.resolve(file.getKey())
                    .normalize();
            if (!file.getValue()
                    .equals(readOrNull(path))) {
                write(path, file.getValue());
                written++;
            }
        }
        var leftOvers = leftOvers();
        for (var leftOver : leftOvers) {
            try {
                Files.delete(base.resolve(leftOver));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        for (var root : roots) {
            deleteEmptyFolders(base.resolve(root));
        }
        return new Written(files.size(), written, leftOvers.size());
    }

    /** The files in the owned folders that the generator does not make, by their path from {@code base}. */
    public List<Path> leftOvers() {
        var out = new ArrayList<Path>();
        var made = files.keySet()
                .stream()
                .map(Path::normalize)
                .toList();
        for (var root : roots) {
            var folder = base.resolve(root);
            if (!Files.isDirectory(folder)) {
                continue;
            }
            try (Stream<Path> found = Files.walk(folder)) {
                found.filter(Files::isRegularFile)
                        .map(base::relativize)
                        .filter(file -> !made.contains(file.normalize()))
                        .sorted()
                        .forEach(out::add);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return out;
    }

    /** What is missing, stale or left over on disk, one line each; empty when the files are fresh. */
    public List<String> problems() {
        var out = new ArrayList<String>();
        for (var file : files.entrySet()) {
            var onDisk = readOrNull(base.resolve(file.getKey())
                    .normalize());
            if (onDisk == null) {
                out.add(file.getKey() + " is missing: run " + generator);
            } else if (!onDisk.equals(file.getValue())) {
                out.add(file.getKey() + " is stale: run " + generator);
            }
        }
        for (var leftOver : leftOvers()) {
            out.add(leftOver + " is made by nothing any more: run " + generator + ", which deletes it");
        }
        return out;
    }

    /** Fails, naming each problem, unless the files on disk are what the generator makes. */
    public void assertFresh() {
        var problems = problems();
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("\n", problems));
        }
    }

    /** The content made for the file whose path from {@code base} ends with {@code suffix}. */
    public String content(String suffix) {
        return files.entrySet()
                .stream()
                .filter(file -> file.getKey()
                        .toString()
                        .replace('\\', '/')
                        .endsWith(suffix))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No file ends with " + suffix));
    }

    /** Writes {@code content} to {@code file}, making its folders. */
    public static void write(Path file, String content) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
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
            for (var folder : folders.filter(Files::isDirectory)
                    .sorted(Comparator.reverseOrder())
                    .toList()) {
                try (Stream<Path> entries = Files.list(folder)) {
                    if (entries.findAny()
                            .isEmpty() && !folder.equals(root)) {
                        Files.delete(folder);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
