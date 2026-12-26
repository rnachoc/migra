package io.github.rnachoc.migra.toolserver.job;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * The results of the tests, from the XML files of surefire and failsafe.
 *
 * <p>The code under test can write these files too, so nothing in them is trusted: no links, no DTD, limited sizes.
 * The numbers are for the agent. The gate counts the tests on its own.
 *
 * @param failed how many tests failed, also those that are not in the list of failures
 * @param failures the first failed tests
 * @param unreadable files that are too large or are not a test report
 * @author Ignacio Rodriguez Caro
 */
record TestReports(int run, int skipped, int failed, List<Failure> failures, int unreadable) {

    private static final Pattern REPORT = Pattern.compile("TEST-.*\\.xml");
    private static final Pattern FRAME = Pattern.compile("\\s*at (?:[^/\\s]*/)*([\\w.$]+)\\.[^.(]+\\((\\w+\\.java:\\d+)\\)");
    private static final int MAX_FILES = 5_000;
    private static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    /** What the summary can show is far less. More would only fill the memory. */
    private static final int MAX_FAILURES = 1_000;
    private static final int MAX_TEXT = 300;

    /**
     * One failed test.
     *
     * @param place file and line in the test, or empty
     * @param rootCause the last exception in the chain, or empty
     */
    record Failure(String test, String message, String place, String rootCause) {}

    /** Reads every report below the directory of a build. */
    static TestReports read(Path directory) {
        Collector collector = new Collector();
        for (Path file : find(directory)) {
            collector.read(file);
        }
        return new TestReports(collector.run, collector.skipped, collector.failed, List.copyOf(collector.failures), collector.unreadable);
    }

    /** Finds the report files, in order. It does not follow links. */
    private static List<Path> find(Path directory) {
        List<Path> files = new ArrayList<>();
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return files;
        }
        try {
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                /** A patch can write below `src`, and not in the build output next to it. */
                @Override
                public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attributes) {
                    return path.endsWith("src") ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                /** Keeps a file that has the name and the place of a report. */
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    Path parent = file.getParent();
                    boolean reports = parent.endsWith("target/surefire-reports") || parent.endsWith("target/failsafe-reports");
                    if (reports && attributes.isRegularFile() && REPORT.matcher(file.getFileName().toString()).matches()) {
                        files.add(file);
                    }
                    return files.size() < MAX_FILES ? FileVisitResult.CONTINUE : FileVisitResult.TERMINATE;
                }

                /** Goes on after a file or directory that cannot be read. */
                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    // A test can leave directories that nobody can read.
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return files.stream().sorted().toList();
    }

    /** Adds up the results of several report files. */
    private static final class Collector {

        private final XMLInputFactory factory = XMLInputFactory.newFactory();
        private final List<Failure> failures = new ArrayList<>();
        private int run;
        private int skipped;
        private int failed;
        private int unreadable;

        /** Creates a collector with a parser that opens nothing outside the file. */
        Collector() {
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        }

        /** Reads one file. One that is too large or is not valid only counts as unreadable. */
        void read(Path file) {
            try {
                if (Files.size(file) > MAX_FILE_BYTES) {
                    unreadable++;
                    return;
                }
                try (InputStream content = new BufferedInputStream(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS))) {
                    read(factory.createXMLStreamReader(content));
                }
            } catch (IOException | XMLStreamException e) {
                unreadable++;
            }
        }

        /** Counts the tests of one report and keeps the failed ones. */
        private void read(XMLStreamReader xml) throws XMLStreamException {
            String type = "";
            String test = "";
            while (xml.hasNext()) {
                int event = xml.next();
                if (event == XMLStreamConstants.DTD) {
                    throw new XMLStreamException("a report has no DTD");
                }
                if (event != XMLStreamConstants.START_ELEMENT) {
                    continue;
                }
                switch (xml.getLocalName()) {
                    case "testcase" -> {
                        run++;
                        type = attribute(xml, "classname");
                        test = type + "#" + attribute(xml, "name");
                    }
                    case "skipped" -> skipped++;
                    case "failure", "error" -> {
                        failed++;
                        if (failures.size() < MAX_FAILURES) {
                            failures.add(failure(xml, type, test));
                        }
                    }
                    default -> { }
                }
            }
        }

        /** Reads a failed test: its message, the first line of the stack in the test, and the root cause. */
        private static Failure failure(XMLStreamReader xml, String type, String test) throws XMLStreamException {
            String message = attribute(xml, "message");
            String exception = attribute(xml, "type");
            String place = "";
            String rootCause = "";
            for (String line : xml.getElementText().split("\n")) {
                Matcher frame = FRAME.matcher(line);
                if (place.isEmpty() && !type.isEmpty() && frame.lookingAt() && frame.group(1).startsWith(type)) {
                    place = frame.group(2);
                } else if (line.startsWith("Caused by: ")) {
                    rootCause = line.substring("Caused by: ".length());
                }
            }
            return new Failure(cut(test), cut(message.isBlank() ? exception : message), cut(place), cut(rootCause));
        }

        /** Keeps one character more than the summary shows, so that it still says that there was more. */
        private static String cut(String text) {
            return text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT + 1);
        }

        /** Returns an attribute, or an empty text if it is not there. */
        private static String attribute(XMLStreamReader xml, String name) {
            String value = xml.getAttributeValue(null, name);
            return value == null ? "" : value;
        }
    }
}
