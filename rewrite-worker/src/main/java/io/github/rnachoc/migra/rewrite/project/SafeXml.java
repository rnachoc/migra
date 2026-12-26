package io.github.rnachoc.migra.rewrite.project;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import java.io.CharConversionException;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.io.UnsupportedEncodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Parses XML of the application without ever reading anything else: no external entity, no DTD and no schema.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class SafeXml {

    /** Not meant to be created. */
    private SafeXml() {
    }

    /** Parses a file, or fails with the name of the file when it is not well-formed. */
    public static Document parse(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            DocumentBuilder builder = factory().newDocumentBuilder();
            // A DOCTYPE is normal in legacy configuration. Its DTD is replaced by an empty one.
            builder.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
            // The default handler prints to stderr.
            builder.setErrorHandler(new DefaultHandler());
            return builder.parse(in);
        } catch (SAXException | CharConversionException | UnsupportedEncodingException e) {
            // The last two say that the bytes are not in the encoding of the file, or that nobody knows it.
            throw new AnalysisException("not well-formed XML: " + file.getFileName(), e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Returns a factory with every way to reach another file closed. The JDK limits on entities stay on. */
    private static DocumentBuilderFactory factory() throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        return factory;
    }
}
