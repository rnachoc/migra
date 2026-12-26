package snippets;

import javax.jws.WebService;

/**
 * Internal stub of the stock service.
 *
 * @author Ignacio Rodriguez Caro
 */
@WebService(endpointInterface = "snippets.T02Stock", targetNamespace = "urn:brisa:stock",
        serviceName = "StockService", portName = "StockPort")
public class T02StockStub implements T02Stock {
    /** Answers with the length of the code, which a test can predict. */
    @Override
    public int stock(String sku) {
        return sku.length();
    }
}
