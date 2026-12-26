package io.github.rnachoc.migra.verifier.characterize;

import io.github.rnachoc.migra.verifier.VerifierException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * The XML report of PIT.
 *
 * @param mutants every change that PIT made to the code
 * @author Ignacio Rodriguez Caro
 */
public record MutationReport(List<Mutant> mutants) {

    /** The end of the name of a test in PIT, which has its class in brackets. */
    private static final Pattern TEST_CLASS = Pattern.compile("\\(([\\w.$]+)\\)$");

    /**
     * One change to the code.
     *
     * @param mutatedClass the class with the change
     * @param detected     whether the tests noticed it, also by a time limit or an error
     * @param killers      the test classes with a test that failed because of it
     * @author Ignacio Rodriguez Caro
     */
    public record Mutant(String mutatedClass, boolean detected, Set<String> killers) {
    }

    /** Keeps a copy of the list. */
    public MutationReport {
        mutants = List.copyOf(mutants);
    }

    /** Reads a report. It fails if there are no mutants, because then PIT did not see the application. */
    public static MutationReport read(Path file) {
        List<Mutant> mutants = new ArrayList<>();
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try (InputStream in = Files.newInputStream(file)) {
            XMLStreamReader xml = factory.createXMLStreamReader(in);
            while (xml.hasNext()) {
                if (xml.next() == XMLStreamConstants.START_ELEMENT && xml.getLocalName().equals("mutation")) {
                    mutants.add(mutant(xml));
                }
            }
        } catch (IOException | XMLStreamException e) {
            throw new VerifierException("cannot read the report of PIT " + file, e);
        }
        if (mutants.isEmpty()) {
            throw new VerifierException(file + " has no mutants");
        }
        return new MutationReport(mutants);
    }

    /** Reads one mutant, from its start to its end. */
    private static Mutant mutant(XMLStreamReader xml) throws XMLStreamException {
        boolean detected = Boolean.parseBoolean(xml.getAttributeValue(null, "detected"));
        String mutatedClass = "";
        Set<String> killers = Set.of();
        while (xml.next() != XMLStreamConstants.END_ELEMENT || !xml.getLocalName().equals("mutation")) {
            if (!xml.isStartElement()) {
                continue;
            }
            // The report has one list of tests with a matrix, and one test without it.
            switch (xml.getLocalName()) {
                case "mutatedClass" -> mutatedClass = xml.getElementText();
                case "killingTests", "killingTest" -> killers = testClasses(xml.getElementText());
                default -> { }
            }
        }
        return new Mutant(mutatedClass, detected, killers);
    }

    /** Returns the classes of a list of tests. */
    private static Set<String> testClasses(String tests) {
        return Pattern.compile("|", Pattern.LITERAL).splitAsStream(tests).filter(test -> !test.isBlank())
                .map(test -> {
                    Matcher matcher = TEST_CLASS.matcher(test.strip());
                    if (!matcher.find()) {
                        throw new VerifierException("a test without a class in the report of PIT: " + test);
                    }
                    return matcher.group(1);
                }).collect(Collectors.toCollection(TreeSet::new));
    }

    /** Returns how many mutants the tests noticed. */
    public long detected() {
        return mutants.stream().filter(Mutant::detected).count();
    }
}
