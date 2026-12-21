package snippets;

import java.net.URL;
import javax.xml.namespace.QName;
import javax.xml.ws.Endpoint;
import javax.xml.ws.Service;

/** Trap 2: JAX-WS client and stub publication with the JDK built-in runtime. */
public final class T02StockClient {

    private static final String NS = "urn:brisa:stock";

    private T02StockClient() {
    }

    public static Endpoint publish(String address) {
        return Endpoint.publish(address, new T02StockStub());
    }

    public static int stock(String address, String sku) throws Exception {
        Service service = Service.create(new URL(address + "?wsdl"), new QName(NS, "StockService"));
        return service.getPort(new QName(NS, "StockPort"), T02Stock.class).stock(sku);
    }
}
