package snippets;

import javax.jws.WebService;

/**
 * Trap 2: JAX-WS service interface. javax.jws and javax.xml.ws leave the JDK in Java 11 (JEP 320).
 *
 * @author Ignacio Rodriguez Caro
 */
@WebService(targetNamespace = "urn:brisa:stock")
public interface T02Stock {
    /** Returns the units in stock of a product. */
    int stock(String sku);
}
