package probe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import javax.xml.ws.Endpoint;
import java.net.ServerSocket;
import org.junit.Test;
import snippets.T01Jaxb;
import snippets.T02StockClient;
import snippets.T11Base64;
import snippets.T16Security;
import org.springframework.security.config.annotation.web.configuration.WebSecurityConfigurerAdapter;

/** Traps 1, 2, 11, 16 on JDK 8: the code compiles (this class exists) and works. Trap 7 is in DataTrapsTest. */
public class CompileTrapsTest {

    @Test
    public void trap01_jaxbMarshalsWithTheJdk() throws Exception {
        assertEquals("<order><id>A1</id></order>", T01Jaxb.marshal("A1"));
    }

    @Test
    public void trap02_jaxWsClientCallsTheStub() throws Exception {
        int port;
        ServerSocket socket = new ServerSocket(0);
        try {
            port = socket.getLocalPort();
        } finally {
            socket.close();
        }
        String address = "http://127.0.0.1:" + port + "/stock";
        Endpoint endpoint = T02StockClient.publish(address);
        try {
            assertEquals(5, T02StockClient.stock(address, "SKU-1"));
        } finally {
            endpoint.stop();
        }
    }

    @Test
    public void trap11_sunMiscBase64BreaksLinesAt76Characters() {
        String encoded = T11Base64.encode(new byte[60]);
        assertEquals(76, encoded.indexOf('\n'));
        assertEquals(81, encoded.length());
    }

    @Test
    public void trap16_securityConfigExtendsTheAdapter() {
        assertTrue(WebSecurityConfigurerAdapter.class.isAssignableFrom(T16Security.class));
    }
}
