package io.github.rnachoc.migra.toolserver.patch;

import io.github.rnachoc.migra.toolserver.Refusal;
import io.github.rnachoc.migra.toolserver.workspace.Text;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A text file as lines, which keeps its encoding and line endings when a patch is applied.
 *
 * @author Ignacio Rodriguez Caro
 */
record TextFile(String path, Charset charset, List<Line> lines) {

    private static final String BYTE_ORDER_MARK = "\ufeff";

    /** @param ending `\n`, `\r\n`, or nothing for a last line without a newline */
    record Line(String text, String ending) {}

    /** Returns a new file without lines. */
    static TextFile empty(String path) {
        return new TextFile(path, StandardCharsets.UTF_8, List.of());
    }

    /** Splits the content of a file into lines. Refuses a binary file. */
    static TextFile decode(String path, byte[] bytes) {
        Text text = Text.decode(bytes)
                .orElseThrow(() -> new Refusal(path + " is a binary file", "Patch text files only."));
        List<Line> lines = new ArrayList<>();
        String content = text.content();
        int start = 0;
        while (start < content.length()) {
            int newline = content.indexOf('\n', start);
            int end = newline < 0 ? content.length() : newline;
            boolean windows = newline > start && content.charAt(newline - 1) == '\r';
            String ending = newline < 0 ? "" : windows ? "\r\n" : "\n";
            lines.add(new Line(content.substring(start, windows ? end - 1 : end), ending));
            start = end + 1;
        }
        return new TextFile(path, text.charset(), List.copyOf(lines));
    }

    /** Says whether no line is left. */
    boolean isEmpty() {
        return lines.isEmpty();
    }

    /** The text for the checks. A byte order mark is not part of it, because neither parser expects one. */
    String content() {
        String content = lines.stream().map(line -> line.text() + line.ending()).collect(Collectors.joining());
        return content.startsWith(BYTE_ORDER_MARK) ? content.substring(1) : content;
    }

    /** Returns the bytes to write, in the encoding that the file had. */
    byte[] encode() {
        String content = lines.stream().map(line -> line.text() + line.ending()).collect(Collectors.joining());
        try {
            ByteBuffer bytes = charset.newEncoder().encode(CharBuffer.wrap(content));
            byte[] result = new byte[bytes.remaining()];
            bytes.get(result);
            return result;
        } catch (CharacterCodingException e) {
            throw new Refusal("%s is in %s, which does not have every character of the patch".formatted(path, charset),
                    "Write these characters as escapes, or without accents.");
        }
    }

    /** Returns the file after the patch. Every old line of the patch must be exactly where the patch says. */
    TextFile apply(FilePatch patch) {
        String ending = lines.isEmpty() || lines.getFirst().ending().isEmpty() ? "\n" : lines.getFirst().ending();
        List<Line> result = new ArrayList<>();
        int next = 0;
        for (Hunk hunk : patch.hunks()) {
            List<String> expected = hunk.oldLines();
            int start = expected.isEmpty() ? hunk.oldStart() : hunk.oldStart() - 1;
            if (start < next || !matchesAt(start, expected)) {
                throw mismatch(hunk, expected);
            }
            result.addAll(lines.subList(next, start));
            next = start;
            for (DiffLine line : hunk.lines()) {
                switch (line.kind()) {
                    case CONTEXT -> result.add(lines.get(next++));
                    case REMOVED -> next++;
                    case ADDED -> result.add(new Line(line.text(), line.endsWithoutNewline() ? "" : ending));
                }
            }
        }
        result.addAll(lines.subList(next, lines.size()));
        return new TextFile(path, charset, closeLines(result, ending));
    }

    /** Only the last line can be without a newline. */
    private static List<Line> closeLines(List<Line> lines, String ending) {
        List<Line> closed = new ArrayList<>(lines);
        for (int index = 0; index < closed.size() - 1; index++) {
            Line line = closed.get(index);
            if (line.ending().isEmpty()) {
                closed.set(index, new Line(line.text(), ending));
            }
        }
        return List.copyOf(closed);
    }

    /** Says whether these lines are in the file, from this position on. */
    private boolean matchesAt(int start, List<String> expected) {
        if (start < 0 || start + expected.size() > lines.size()) {
            return false;
        }
        for (int index = 0; index < expected.size(); index++) {
            if (!lines.get(start + index).text().equals(expected.get(index))) {
                return false;
            }
        }
        return true;
    }

    /** Creates the refusal of a hunk that does not match, and looks for the place where it would. */
    private Refusal mismatch(Hunk hunk, List<String> expected) {
        String reason = "the hunk at line %d of %s does not match the file".formatted(hunk.oldStart(), path);
        for (int start = 0; !expected.isEmpty() && start <= lines.size() - expected.size(); start++) {
            if (matchesAt(start, expected)) {
                return new Refusal(reason, "Its lines are at line %d. Correct the header, and keep the hunks in order."
                        .formatted(start + 1));
            }
        }
        return new Refusal(reason, "Read the file again with read_file and copy the lines exactly, with their spaces.");
    }
}
