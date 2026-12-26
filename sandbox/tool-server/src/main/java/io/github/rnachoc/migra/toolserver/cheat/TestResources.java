package io.github.rnachoc.migra.toolserver.cheat;

import java.io.StringReader;
import java.util.Set;
import java.util.regex.Pattern;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Tells the test data from the configuration in the files next to the tests. The configuration has to move with the
 * libraries. Everything else is input or an expected result, and stays as it is.
 *
 * @author Ignacio Rodriguez Caro
 */
final class TestResources {

    private static final Pattern CONFIGURATION_NAME = Pattern.compile(
            "(?:application|bootstrap|spring|log4j2?|logback|logging|commons-logging|hibernate|persistence|jdbc|datasource|"
                    + "database|db|ehcache|quartz|jndi|mybatis)(?:[-_.](?:tests?|it|ci|integration(?:-?test)?|dev|local|default|mock|"
                    + "h2|hsqldb|postgres(?:ql)?|mysql|oracle))?\\.(?:properties|ya?ml|factories|imports|handlers|schemas)"
                    + "|.*\\.imports");
    private static final Set<String> CONFIGURATION_ROOTS = Set.of(
            "beans", "configuration", "Configuration", "log4j:configuration", "persistence", "entity-mappings",
            "hibernate-configuration", "hibernate-mapping", "web-app", "web-fragment", "ejb-jar", "ehcache", "mapper",
            "validation-config", "constraint-mappings", "faces-config", "taglib");
    /** Also a `select`: a view can hold a fixed value. */
    private static final Pattern HAS_ROWS = Pattern.compile(
            "\\binsert\\b|\\bselect\\b|\\b(?:merge|replace)\\s+into\\b|\\bupdate\\s+[\\w.\"`\\[\\]]+\\s+set\\b|\\bdelete\\s+from\\b|\\bcopy\\s",
            Pattern.CASE_INSENSITIVE);

    /** Not used: this class only has static methods. */
    private TestResources() {}

    /** Says whether a change is about test data. A new file is not, because no old test reads it. */
    static boolean isTestData(FileChange change) {
        if (change.before() == null || change.isJava() || !JavaRules.isTestSource(change.path())) {
            return false;
        }
        String name = change.path().substring(change.path().lastIndexOf('/') + 1);
        boolean before = isConfiguration(name, change.before());
        boolean after = change.after() == null || isConfiguration(name, change.after());
        return !before || !after;
    }

    /** Tells configuration by the first element of an XML file, the statements of a SQL file, or the name. */
    private static boolean isConfiguration(String name, String content) {
        if (name.endsWith(".xml")) {
            return CONFIGURATION_ROOTS.contains(rootOf(content));
        }
        if (name.endsWith(".sql")) {
            return !HAS_ROWS.matcher(content).find();
        }
        return CONFIGURATION_NAME.matcher(name).matches();
    }

    /** The name of the first element, or an empty text if it is not XML. */
    private static String rootOf(String xml) {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try {
            XMLStreamReader reader = factory.createXMLStreamReader(new StringReader(xml));
            while (reader.hasNext()) {
                if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                    String prefix = reader.getPrefix();
                    return prefix == null || prefix.isEmpty() ? reader.getLocalName() : prefix + ":" + reader.getLocalName();
                }
            }
            return "";
        } catch (XMLStreamException e) {
            return "";
        }
    }
}
