package io.github.rnachoc.migra.rewrite.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Reads the configuration files and pages of a module as text, line by line.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class ConfigReader {

    private static final long MAX_BYTES = 1_048_576;
    private static final Set<String> MARKUP = Set.of("xml", "jsp", "jspf", "jspx", "tag", "tagx", "tld", "xhtml");
    private static final Set<String> PLAIN = Set.of("properties", "yml", "yaml", "factories");
    /** A server runs the code in the HTML comments of these pages. Only their own comments are comments. */
    private static final Set<String> PAGES = Set.of("jsp", "jspf", "tag");
    /** How a comment starts in XML and in pages, and how each one ends. */
    private static final Pattern COMMENT_START = Pattern.compile("<!--|<%--");
    private static final Pattern PAGE_COMMENT_START = Pattern.compile("<%--");
    private static final Map<String, String> COMMENT_END = Map.of("<!--", "-->", "<%--", "--%>");

    /** A name in a file. */
    public record NameUse(int line, String name) {
    }

    /**
     * A file with the names it holds.
     *
     * @param kind       what it configures, or its extension
     * @param version    version in its root element, or {@code null}
     * @param namespaces XML namespaces that its root element declares
     */
    public record ScannedFile(Path path, String kind, String version, List<String> namespaces, List<NameUse> names) {
    }

    /** The files of a directory, and what was left out: files because of their size, and symbolic links. */
    public record Scan(List<ScannedFile> files, List<Path> tooLarge, List<Path> links) {
    }

    /** Reads every configuration file and page under a directory, ordered by path. */
    public Scan read(Path directory) {
        List<ScannedFile> files = new ArrayList<>();
        List<Path> tooLarge = new ArrayList<>();
        List<Path> links = new ArrayList<>();
        if (!Files.isDirectory(directory)) {
            return new Scan(files, tooLarge, links);
        }
        try (Stream<Path> found = Files.walk(directory)) {
            for (Path file : found.sorted().toList()) {
                if (Files.isSymbolicLink(file)) {
                    links.add(file);
                } else if (isText(file) && Files.size(file) > MAX_BYTES) {
                    tooLarge.add(file);
                } else if (isText(file)) {
                    files.add(scan(file));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new Scan(files, tooLarge, links);
    }

    /** Reads one file. */
    private static ScannedFile scan(Path file) throws IOException {
        // Names of classes are ASCII. This charset reads any byte, so an old encoding is not an error.
        String text = Files.readString(file, StandardCharsets.ISO_8859_1);
        String extension = extension(file);
        XmlKind xml = "xml".equals(extension) ? XmlKind.of(file)
                : new XmlKind(extension.isEmpty() ? "service" : extension, null, List.of());
        List<NameUse> names = new ArrayList<>();
        int number = 0;
        for (String line : withoutComments(text, extension).split("\n", -1)) {
            number++;
            for (String name : NamesInText.find(line)) {
                names.add(new NameUse(number, name));
            }
        }
        return new ScannedFile(file, xml.kind(), xml.version(), xml.namespaces(), List.copyOf(names));
    }

    /** Says whether a file is one that can name classes. */
    private static boolean isText(Path file) {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        String extension = extension(file);
        return MARKUP.contains(extension) || PLAIN.contains(extension)
                || file.toString().replace('\\', '/').contains("/META-INF/services/");
    }

    /** Returns the text with every comment blank, and the same lines as before. */
    private static String withoutComments(String text, String extension) {
        return MARKUP.contains(extension)
                ? withoutMarkupComments(text, PAGES.contains(extension) ? PAGE_COMMENT_START : COMMENT_START)
                : text.replaceAll("(?m)^[ \t]*+[#!].*+$", "");
    }

    /** Returns markup with every comment blank. A comment that never ends goes on until the end of the file. */
    private static String withoutMarkupComments(String text, Pattern commentStart) {
        StringBuilder result = new StringBuilder(text.length());
        Matcher start = commentStart.matcher(text);
        int position = 0;
        while (start.find(position)) {
            result.append(text, position, start.start());
            String endMark = COMMENT_END.get(start.group());
            int end = text.indexOf(endMark, start.end());
            position = end < 0 ? text.length() : end + endMark.length();
            text.substring(start.start(), position).chars().filter(character -> character == '\n')
                    .forEach(_ -> result.append('\n'));
        }
        return result.append(text, position, text.length()).toString();
    }

    /** Returns the extension of a file in lower case, or an empty text. */
    private static String extension(Path file) {
        String name = file.getFileName().toString();
        if (file.toString().replace('\\', '/').contains("/META-INF/services/")) {
            return "";
        }
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }
}
