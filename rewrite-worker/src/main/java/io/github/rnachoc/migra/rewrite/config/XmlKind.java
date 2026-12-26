package io.github.rnachoc.migra.rewrite.config;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import io.github.rnachoc.migra.rewrite.project.SafeXml;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import javax.xml.XMLConstants;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;

/**
 * What the root element of an XML file says about it.
 *
 * @param version {@code null} when the root element has none
 * @author Ignacio Rodriguez Caro
 */
record XmlKind(String kind, String version, List<String> namespaces) {

    /** Reads the root element of a file. A file that is not well-formed gets the kind {@code broken-xml}. */
    static XmlKind of(Path file) {
        Document document;
        try {
            document = SafeXml.parse(file);
        } catch (AnalysisException _) {
            return new XmlKind("broken-xml", null, List.of());
        }
        Element root = document.getDocumentElement();
        String version = root.getAttribute("version");
        return new XmlKind(kind(document, root), version.isEmpty() ? null : version, namespaces(root));
    }

    /** Names the kind of file after its root element, its namespace and its DTD. */
    private static String kind(Document document, Element root) {
        String namespace = root.getNamespaceURI() == null ? "" : root.getNamespaceURI();
        String dtd = document.getDoctype() == null ? "" : String.valueOf(document.getDoctype().getPublicId());
        return switch (root.getLocalName()) {
            case "beans" -> namespace.startsWith("http://www.springframework.org/") || dtd.contains("SPRING")
                    ? "spring-beans" : "other";
            case "web-app", "persistence", "hibernate-mapping", "hibernate-configuration" -> root.getLocalName();
            case "taglib" -> "tag-library";
            case "mapper" -> dtd.contains("mybatis") ? "mybatis-mapper" : "other";
            case "configuration" -> configuration(namespace, dtd);
            case "Configuration" -> "log4j2";
            default -> "other";
        };
    }

    /** Tells apart the libraries whose files start with {@code configuration}. Logback uses no namespace. */
    private static String configuration(String namespace, String dtd) {
        if (dtd.contains("mybatis")) {
            return "mybatis-config";
        }
        return namespace.contains("log4j") ? "log4j" : "logback";
    }

    /** Returns the namespaces that the root element declares, ordered. */
    private static List<String> namespaces(Element root) {
        TreeSet<String> found = new TreeSet<>();
        NamedNodeMap attributes = root.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Attr attribute = (Attr) attributes.item(i);
            if (XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attribute.getNamespaceURI())
                    && !XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI.equals(attribute.getValue())) {
                found.add(attribute.getValue());
            }
        }
        return new ArrayList<>(found);
    }
}
