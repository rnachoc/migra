package snippets;

import java.io.StringWriter;
import javax.xml.bind.JAXBContext;
import javax.xml.bind.Marshaller;
import javax.xml.bind.annotation.XmlRootElement;

/**
 * Trap 1: JAXB lives in the JDK up to Java 10 (JEP 320).
 *
 * @author Ignacio Rodriguez Caro
 */
public final class T01Jaxb {

    /** The order, as JAXB sees it. */
    @XmlRootElement(name = "order")
    public static class Order {
        public String id;
    }

    /** There are no instances: every method is static. */
    private T01Jaxb() {
    }

    /** Writes an order as XML. */
    public static String marshal(String id) throws Exception {
        Order order = new Order();
        order.id = id;
        Marshaller marshaller = JAXBContext.newInstance(Order.class).createMarshaller();
        marshaller.setProperty(Marshaller.JAXB_FRAGMENT, Boolean.TRUE);
        StringWriter out = new StringWriter();
        marshaller.marshal(order, out);
        return out.toString();
    }
}
