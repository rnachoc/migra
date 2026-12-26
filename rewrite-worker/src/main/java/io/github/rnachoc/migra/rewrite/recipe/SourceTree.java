package io.github.rnachoc.migra.rewrite.recipe;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The files of an application without the output of its builds. It finds what a run in the sandbox changed by comparing
 * the bytes, and takes only that into the workspace.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class SourceTree {

    /** What happened to a file. */
    public enum Change {
        ADDED, CHANGED, DELETED
    }

    private final Path root;

    /** Creates it for the directory of an application. */
    public SourceTree(Path root) {
        this.root = root;
    }

    /** Returns every file that is different in another tree, by its path with slashes. */
    public SortedMap<String, Change> changesTo(SourceTree after) {
        SortedSet<String> before = files();
        SortedMap<String, Change> changes = new TreeMap<>();
        try {
            for (String file : after.files()) {
                if (!before.remove(file)) {
                    changes.put(file, Change.ADDED);
                } else if (Files.mismatch(root.resolve(file), after.root.resolve(file)) >= 0) {
                    changes.put(file, Change.CHANGED);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        before.forEach(file -> changes.put(file, Change.DELETED));
        return changes;
    }

    /** Makes changes of another tree here too. */
    public void take(SourceTree after, SortedMap<String, Change> changes) {
        try {
            for (var change : changes.entrySet()) {
                Path target = root.resolve(change.getKey());
                if (change.getValue() == Change.DELETED) {
                    Files.delete(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(after.root.resolve(change.getKey()), target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns the paths of the files. A directory called target next to a POM is the output of a build.
     *
     * @throws AnalysisException if there is a link or another special file, which could lead out of the tree
     */
    private SortedSet<String> files() {
        SortedSet<String> files = new TreeSet<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {

                /** Skips the output of the builds and the data of Git. */
                @Override
                public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                    boolean output = directory.endsWith("target") && Files.exists(directory.resolveSibling("pom.xml"));
                    return output || directory.equals(root.resolve(".git")) ? FileVisitResult.SKIP_SUBTREE
                            : FileVisitResult.CONTINUE;
                }

                /** Adds one file. */
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    String path = root.relativize(file).toString().replace('\\', '/');
                    if (!attributes.isRegularFile()) {
                        throw new AnalysisException("not a regular file: " + path);
                    }
                    files.add(path);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return files;
    }
}
