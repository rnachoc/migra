package io.github.rnachoc.migra.toolserver.cheat;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Reads the XML of a pom.xml.
 *
 * @author Ignacio Rodriguez Caro
 */
final class PomXml {

    private static final Set<String> ENCODINGS = Set.of("UTF-8", "ISO-8859-1", "US-ASCII", "WINDOWS-1252");

    /** Not used: this class only has static methods. */
    private PomXml() {}

    /** Returns the `project` element. */
    static Element parse(String path, String xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            // Without a DOCTYPE there are no entities, so the text is what it says.
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler());
            var document = builder.parse(new InputSource(new StringReader(xml)));
            String encoding = document.getXmlEncoding();
            if (encoding != null && !ENCODINGS.contains(encoding.toUpperCase(Locale.ROOT))) {
                throw new Refusal(path + " declares an encoding that is not supported", "Declare UTF-8.");
            }
            return document.getDocumentElement();
        } catch (SAXException e) {
            throw new Refusal(path + " is not plain, well formed XML", "Send a patch that leaves valid XML without a DOCTYPE.");
        } catch (IOException | ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Returns the elements directly inside an element. */
    static List<Element> children(Element element) {
        List<Element> children = new ArrayList<>();
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element child) {
                children.add(child);
            }
        }
        return children;
    }

    /** Returns the first child with this name. */
    static Optional<Element> child(Element element, String name) {
        return children(element).stream().filter(child -> child.getTagName().equals(name)).findFirst();
    }

    /** Returns the text of a child, or an empty text if there is none. */
    static String childText(Element element, String name) {
        return child(element, name).map(child -> child.getTextContent().strip()).orElse("");
    }

    /** Returns the names of the profiles. */
    static Set<String> profilesOf(Element project) {
        return profiles(project).stream().map(PomXml::idOf).collect(Collectors.toSet());
    }

    /** Returns the name of a profile. Maven calls one without a name `default`. */
    private static String idOf(Element profile) {
        String id = childText(profile, "id");
        return id.isEmpty() ? "default" : id;
    }

    /**
     * Returns the profiles of a file that are active when the build asks for one. Like in Maven, those that are active
     * by default only are if the file does not have that one.
     *
     * @param name the profile, or an empty text for a build without `-P`
     */
    static List<Element> activeProfiles(Element project, String name) {
        List<Element> named = profiles(project).stream().filter(profile -> idOf(profile).equals(name)).toList();
        return !named.isEmpty() ? named : profiles(project).stream()
                .filter(profile -> child(profile, "activation").map(activation -> childText(activation, "activeByDefault")).orElse("").equals("true"))
                .toList();
    }

    /** Returns when a profile is active on its own, as text to compare. */
    static String activationOf(Element project, String name) {
        return profiles(project).stream()
                .filter(profile -> idOf(profile).equals(name))
                .flatMap(profile -> child(profile, "activation").stream())
                .map(PomXml::textOf)
                .collect(Collectors.joining(" "));
    }

    /** Returns an element as text, without blanks and comments. */
    private static String textOf(Element element) {
        List<Element> children = children(element);
        String content = children.isEmpty()
                ? element.getTextContent().strip()
                : children.stream().map(PomXml::textOf).collect(Collectors.joining());
        return "<" + element.getTagName() + ">" + content + "</" + element.getTagName() + ">";
    }

    /** Returns the `profile` elements. */
    private static List<Element> profiles(Element project) {
        return child(project, "profiles").map(PomXml::children).orElse(List.of());
    }

    /** The properties of the project, and over them those of the active profiles. */
    static Map<String, String> propertiesOf(Element project, String profile) {
        Map<String, String> properties = new HashMap<>();
        collectProperties(project, properties);
        activeProfiles(project, profile).forEach(active -> collectProperties(active, properties));
        return properties;
    }

    /** Adds the properties of a project or of a profile. They replace those with the same name. */
    private static void collectProperties(Element owner, Map<String, String> into) {
        children(owner).stream()
                .filter(PomXml::isPropertyList)
                .flatMap(list -> children(list).stream())
                .forEach(property -> into.put(property.getTagName(), property.getTextContent().strip()));
    }

    /** Says whether this is the `properties` of a project or a profile, and not a setting with that name. */
    static boolean isPropertyList(Element element) {
        return element.getTagName().equals("properties")
                && element.getParentNode() instanceof Element parent
                && (parent.getTagName().equals("project") || parent.getTagName().equals("profile"));
    }
}
