package snippets;

import java.io.StringWriter;
import javax.xml.bind.JAXBContext;
import javax.xml.bind.Marshaller;
import javax.xml.bind.annotation.XmlRootElement;

/** Trap 1: JAXB lives in the JDK up to Java 10 (JEP 320). */
public final class T01Jaxb {

    @XmlRootElement(name = "order")
    public static class Order {
        public String id;
    }

    private T01Jaxb() {
    }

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
