package io.github.rnachoc.migra.toolserver.workspace;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The files of the step. Every path that the agent sends is checked here: it is plain, relative and has no symbolic
 * link in it, so it cannot leave the workspace.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Workspace {

    public static final int MAX_FILE_BYTES = 1024 * 1024;

    private static final int MAX_PATH_LENGTH = 400;
    private static final int MAX_LINE_LENGTH = 200;
    /** A segment does not end in a dot or a space, which Windows drops, so `..` is not one either. */
    private static final Pattern PLAIN_PATH = Pattern.compile(
            "(?:[A-Za-z0-9._$+@()-]|(?<=[^/]) )*(?<=[A-Za-z0-9_$+@()-])(?:/(?:[A-Za-z0-9._$+@()-]|(?<=[^/]) )*(?<=[A-Za-z0-9_$+@()-]))*");
    private static final Set<PosixFilePermission> NEW_FILE = PosixFilePermissions.fromString("rw-r--r--");
    private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");

    private final Path root;

    /** Creates a workspace for an existing directory. */
    public Workspace(Path root) {
        this.root = root;
    }

    /** One line that a search found. The first line of a file is 1. */
    public record Match(String path, int line, String text) {}

    /** Every file below a directory, in order. An empty path is the whole workspace. */
    public List<String> files(String directory) {
        Path start = directory.isEmpty() ? root : resolve(directory);
        if (!Files.exists(start, LinkOption.NOFOLLOW_LINKS)) {
            throw new Refusal("there is no " + directory, "Call list_files without a path to see what there is.");
        }
        List<String> files = new ArrayList<>();
        try {
            Files.walkFileTree(start, new SimpleFileVisitor<>() {
                /** Leaves out Git data and build output. */
                @Override
                public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attributes) {
                    return isHidden(path) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                /** Keeps normal files, without links. */
                @Override
                public FileVisitResult visitFile(Path path, BasicFileAttributes attributes) {
                    // No tool can use a name with a control character, and it would break the list.
                    if (attributes.isRegularFile() && !CONTROL.matcher(path.toString()).find()) {
                        files.add(relative(path));
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return files.stream().sorted().toList();
    }

    /** The content of a file, or nothing if it does not exist. */
    public Optional<byte[]> read(String path) {
        Path file = resolve(path);
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new Refusal(path + " is not a file", "Call list_files with this path.");
            }
            if (Files.size(file) > MAX_FILE_BYTES) {
                throw new Refusal("%s is larger than %d bytes".formatted(path, MAX_FILE_BYTES),
                        "Work without this file. It is probably data or a generated file.");
            }
            return Optional.of(Files.readAllBytes(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Finds a literal text, in text files of a normal size only. */
    public List<Match> search(String text, String directory, int limit) {
        List<Match> matches = new ArrayList<>();
        for (String path : files(directory)) {
            List<String> lines = readText(path).map(content -> content.lines().toList()).orElse(List.of());
            for (int index = 0; index < lines.size(); index++) {
                if (matches.size() >= limit) {
                    return List.copyOf(matches);
                }
                if (lines.get(index).contains(text)) {
                    matches.add(new Match(path, index + 1, shorten(lines.get(index).strip())));
                }
            }
        }
        return List.copyOf(matches);
    }

    /** For a path that {@link #files} returned, also one that the tools refuse. Nothing for a binary or a large file. */
    public Optional<String> readText(String path) {
        Path file = root.resolve(path);
        try {
            if (Files.size(file) > MAX_FILE_BYTES) {
                return Optional.empty();
            }
            return Text.decode(Files.readAllBytes(file)).map(Text::content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Cuts a long line, so that one match cannot fill the answer. */
    private static String shorten(String line) {
        return line.length() <= MAX_LINE_LENGTH ? line : line.substring(0, MAX_LINE_LENGTH) + "...";
    }

    /**
     * Writes all files or none. A null content deletes the file.
     *
     * <p>Only a crash of this process between two files can leave a part of the change behind.
     */
    public void write(Map<String, byte[]> contents) {
        Map<Path, byte[]> changes = new LinkedHashMap<>();
        contents.forEach((path, content) -> changes.put(resolve(path), content));
        Deque<Undo> done = new ArrayDeque<>();
        try {
            for (Map.Entry<Path, byte[]> change : changes.entrySet()) {
                createDirectories(change.getKey().getParent(), done);
                byte[] before = Files.exists(change.getKey()) ? Files.readAllBytes(change.getKey()) : null;
                put(change.getKey(), change.getValue());
                done.push(() -> put(change.getKey(), before));
            }
        } catch (IOException e) {
            undo(done, e);
            throw new UncheckedIOException(e);
        }
    }

    /** Takes one step of a write back. */
    private interface Undo {
        /** Takes the step back. */
        void run() throws IOException;
    }

    /** Takes back every step that was done, the last one first. It goes on if one of them fails. */
    private static void undo(Deque<Undo> done, IOException cause) {
        for (Undo step : done) {
            try {
                step.run();
            } catch (IOException e) {
                cause.addSuppressed(e);
            }
        }
    }

    /** Creates the missing directories of a new file, and notes how to remove them again. */
    private static void createDirectories(Path directory, Deque<Undo> done) throws IOException {
        if (Files.isDirectory(directory)) {
            return;
        }
        createDirectories(directory.getParent(), done);
        Files.createDirectory(directory);
        done.push(() -> Files.delete(directory));
    }

    /** Through a temporary file, so that nobody reads half a file. */
    private static void put(Path file, byte[] content) throws IOException {
        if (content == null) {
            Files.deleteIfExists(file);
            return;
        }
        Path temporary = Files.createTempFile(file.getParent(), ".", ".migra-tmp");
        try {
            Files.write(temporary, content);
            Files.setPosixFilePermissions(temporary, Files.exists(file) ? Files.getPosixFilePermissions(file) : NEW_FILE);
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /** Turns a path of the agent into a real one, or refuses it. Every tool goes through here. */
    private Path resolve(String path) {
        if (path.length() > MAX_PATH_LENGTH || !PLAIN_PATH.matcher(path).matches()) {
            throw new Refusal("this is not a plain relative path",
                    "Use a path as list_files shows it: relative to the workspace, with `/`, without `..`, and with "
                            + "letters, digits and ._$+@()- only.");
        }
        Path current = root;
        for (String segment : path.split("/")) {
            checkSpelling(current, segment, path);
            current = current.resolve(segment);
            if (Files.isSymbolicLink(current)) {
                throw new Refusal(path + " goes through a symbolic link", "Use the path of the real file.");
            }
            if (isHidden(current)) {
                throw new Refusal(path + " is not part of the application", "Work with the source files only.");
            }
        }
        return current;
    }

    /** `POM.xml` next to `pom.xml` would be a second file here and the same file on Windows and macOS. */
    private static void checkSpelling(Path directory, String segment, String path) {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new Refusal(path + " goes through a file", "Call list_files to see the directories.");
        }
        if (Files.exists(directory.resolve(segment), LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (Path entry : entries) {
                if (entry.getFileName().toString().equalsIgnoreCase(segment)) {
                    throw new Refusal("%s exists with other capitals: %s".formatted(path, entry.getFileName()),
                            "Use the name exactly as list_files shows it.");
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Git data and build output. Below `src`, `target` is a normal directory name. */
    private boolean isHidden(Path path) {
        Path relative = root.relativize(path);
        boolean inSources = false;
        for (Path segment : relative) {
            String name = segment.toString();
            if (name.equalsIgnoreCase(".git") || name.equalsIgnoreCase("target") && !inSources) {
                return true;
            }
            inSources |= name.equals("src");
        }
        return false;
    }

    /** Returns the path as the agent sees it. */
    private String relative(Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }
}
