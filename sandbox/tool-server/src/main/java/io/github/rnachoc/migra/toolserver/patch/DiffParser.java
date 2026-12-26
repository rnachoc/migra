package io.github.rnachoc.migra.toolserver.patch;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a unified diff. It is strict, and refuses what a tolerant reader would guess, so that the change that is
 * checked is the change that is written.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class DiffParser {

    public static final int MAX_CHARACTERS = 64 * 1024;
    static final int MAX_FILES = 10;
    static final int MAX_CHANGED_LINES = 400;

    private static final String NO_FILE = "/dev/null";
    private static final Pattern GIT_HEADER = Pattern.compile("diff --git a/(.+) b/\\1");
    private static final Pattern HUNK_HEADER =
            Pattern.compile("@@ -(\\d{1,7})(?:,(\\d{1,7}))? \\+(\\d{1,7})(?:,(\\d{1,7}))? @@.*");
    private static final Pattern HARMLESS_HEADER =
            Pattern.compile("|index [0-9a-f]+\\.\\.[0-9a-f]+(?: 100(?:644|755))?|new file mode 100644|deleted file mode 100(?:644|755)");
    private static final String FORMAT_HINT = "Send a plain unified diff, as `git diff` prints it: `--- a/path`, "
            + "`+++ b/path` and hunks `@@ -start,count +start,count @@` whose counts match their lines. "
            + "No renames, file modes, binary files or text around it.";

    /** Reads a diff and checks its limits. */
    List<FilePatch> parse(String diff) {
        if (diff.length() > MAX_CHARACTERS) {
            throw tooLarge("%d characters, and the limit is %d".formatted(diff.length(), MAX_CHARACTERS));
        }
        List<FilePatch> patches = new Reader(diff.lines().toList()).read();
        if (patches.size() > MAX_FILES) {
            throw tooLarge("%d files, and the limit is %d".formatted(patches.size(), MAX_FILES));
        }
        int changed = patches.stream().mapToInt(patch -> patch.added() + patch.removed()).sum();
        if (changed > MAX_CHANGED_LINES) {
            throw tooLarge("%d changed lines, and the limit is %d".formatted(changed, MAX_CHANGED_LINES));
        }
        return patches;
    }

    /** Creates the refusal of a patch that is over a limit. */
    private static Refusal tooLarge(String reason) {
        return new Refusal("the patch has " + reason, "Send it as several smaller patches.");
    }

    /** Goes through the lines of one diff, from the first to the last. */
    private static final class Reader {

        private final List<String> lines;
        private int position;

        /** Starts at the first line. */
        Reader(List<String> lines) {
            this.lines = lines;
        }

        /** Reads every file of the diff. A line that belongs to none of them is an error. */
        List<FilePatch> read() {
            List<FilePatch> patches = new ArrayList<>();
            Set<String> paths = new HashSet<>();
            String announced = null;
            while (position < lines.size()) {
                String line = lines.get(position);
                Matcher git = GIT_HEADER.matcher(line);
                if (line.startsWith("--- ")) {
                    FilePatch patch = readFile();
                    if (announced != null && !announced.equals(patch.path())) {
                        throw malformed("the headers name two files, " + announced + " and " + patch.path());
                    }
                    if (!paths.add(patch.path())) {
                        throw malformed(patch.path() + " is in the diff twice");
                    }
                    announced = null;
                    patches.add(patch);
                } else if (git.matches() && announced == null) {
                    announced = git.group(1);
                    position++;
                } else if (HARMLESS_HEADER.matcher(line).matches()) {
                    position++;
                } else {
                    throw malformed("this is not expected here");
                }
            }
            if (announced != null || patches.isEmpty()) {
                throw malformed("there is no change to apply");
            }
            return List.copyOf(patches);
        }

        /** Reads the part of one file: its two header lines and its hunks. */
        private FilePatch readFile() {
            String oldPath = pathOf(lines.get(position++));
            if (position >= lines.size() || !lines.get(position).startsWith("+++ ")) {
                throw malformed("a `+++` line is missing");
            }
            String newPath = pathOf(lines.get(position++));
            boolean create = oldPath.equals(NO_FILE);
            boolean delete = newPath.equals(NO_FILE);
            boolean prefixed = (create || oldPath.startsWith("a/")) && (delete || newPath.startsWith("b/"));
            String from = create || !prefixed ? oldPath : oldPath.substring(2);
            String to = delete || !prefixed ? newPath : newPath.substring(2);
            if (create == delete && !from.equals(to) || create && delete) {
                throw malformed("the `---` and `+++` lines name different files");
            }

            List<Hunk> hunks = new ArrayList<>();
            while (position < lines.size() && lines.get(position).startsWith("@@ ")) {
                hunks.add(readHunk());
            }
            FilePatch patch = new FilePatch(create ? to : from,
                    create ? FilePatch.Action.CREATE : delete ? FilePatch.Action.DELETE : FilePatch.Action.CHANGE,
                    List.copyOf(hunks));
            checkContent(patch);
            return patch;
        }

        /** Refuses a part that changes nothing, and a new or deleted file with other lines than its own. */
        private void checkContent(FilePatch patch) {
            if (patch.added() + patch.removed() == 0) {
                throw malformed("nothing changes in " + patch.path());
            }
            int context = patch.hunks().stream().mapToInt(hunk -> hunk.count(DiffLine.Kind.CONTEXT)).sum();
            boolean onlyAdds = context + patch.removed() == 0;
            boolean onlyRemoves = context + patch.added() == 0;
            if (patch.action() == FilePatch.Action.CREATE && !onlyAdds
                    || patch.action() == FilePatch.Action.DELETE && !onlyRemoves) {
                throw malformed("a new file can only have `+` lines, and a deleted file only `-` lines");
            }
        }

        /** Without the time that some tools write after a tab. */
        private static String pathOf(String header) {
            String path = header.substring("--- ".length());
            int tab = path.indexOf('\t');
            return tab < 0 ? path : path.substring(0, tab);
        }

        /** Reads a hunk with exactly the number of lines that its header says. */
        private Hunk readHunk() {
            Matcher header = HUNK_HEADER.matcher(lines.get(position));
            if (!header.matches()) {
                throw malformed("this hunk header is not valid");
            }
            position++;
            int oldLeft = countOf(header.group(2));
            int newLeft = countOf(header.group(4));
            List<DiffLine> body = new ArrayList<>();
            while (oldLeft > 0 || newLeft > 0) {
                if (position >= lines.size()) {
                    throw malformed("the hunk ends before the number of lines in its header");
                }
                DiffLine line = readLine(lines.get(position));
                oldLeft -= line.kind() == DiffLine.Kind.ADDED ? 0 : 1;
                newLeft -= line.kind() == DiffLine.Kind.REMOVED ? 0 : 1;
                if (oldLeft < 0 || newLeft < 0) {
                    throw malformed("the hunk has more lines than its header says");
                }
                position++;
                body.add(line);
            }
            return new Hunk(Integer.parseInt(header.group(1)), List.copyOf(body));
        }

        /** Reads a line count. When a header leaves it out, it is 1. */
        private static int countOf(String count) {
            return count == null ? 1 : Integer.parseInt(count);
        }

        /** Reads one line of a hunk, with the note about a missing newline that can follow it. */
        private DiffLine readLine(String line) {
            DiffLine.Kind kind = switch (line.isEmpty() ? ' ' : line.charAt(0)) {
                case ' ' -> DiffLine.Kind.CONTEXT;
                case '-' -> DiffLine.Kind.REMOVED;
                case '+' -> DiffLine.Kind.ADDED;
                default -> throw malformed("a line in a hunk starts with a space, `-` or `+`");
            };
            boolean last = position + 1 < lines.size() && lines.get(position + 1).startsWith("\\ ");
            if (last) {
                position++;
            }
            return new DiffLine(kind, line.isEmpty() ? "" : line.substring(1), last);
        }

        /** Creates the refusal of a diff with an error, with the line where the reader stopped. */
        private Refusal malformed(String reason) {
            return new Refusal("the patch is not valid near its line %d: %s".formatted(position + 1, reason), FORMAT_HINT);
        }
    }
}
