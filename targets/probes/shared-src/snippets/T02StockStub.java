package snippets;

import javax.jws.WebService;

/** Internal stub of the stock service. */
@WebService(endpointInterface = "snippets.T02Stock", targetNamespace = "urn:brisa:stock",
        serviceName = "StockService", portName = "StockPort")
public class T02StockStub implements T02Stock {
    @Override
    public int stock(String sku) {
        return sku.length();
    }
}
