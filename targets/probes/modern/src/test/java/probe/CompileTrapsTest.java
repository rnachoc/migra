package probe;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Traps 1, 2, 7, 11, 16 on JDK 25: the same legacy file no longer compiles, for the reason the trap names.
 *
 * @author Ignacio Rodriguez Caro
 */
class CompileTrapsTest {

    /** Checks that the code does not compile, and that the reason is the expected one. */
    private static void assertFailsWith(Snippets.Result result, String expected) {
        assertFalse(result.ok(), "expected a compile error");
        assertTrue(result.toString().contains(expected), () -> "missing '" + expected + "' in:\n" + result);
    }

    /** Java 11 removed JAXB. */
    @Test
    void trap01_jaxbIsGoneFromTheJdk() throws Exception {
        assertFailsWith(Snippets.compile("T01Jaxb"), "package javax.xml.bind does not exist");
    }

    /** Java 11 removed JAX-WS and its annotations. */
    @Test
    void trap02_jaxWsIsGoneFromTheJdk() throws Exception {
        Snippets.Result r = Snippets.compile("T02Stock", "T02StockStub", "T02StockClient");
        assertFailsWith(r, "package javax.jws does not exist");
        assertFailsWith(r, "package javax.xml.ws does not exist");
    }

    /** Changing the imports to `jakarta` does not bring the old API back. */
    @Test
    void trap07_legacyCriteriaApiIsRemoved() throws Exception {
        Snippets.Result r = Snippets.compile(Snippets.JAKARTA, "T07Product", "T07Criteria");
        assertFailsWith(r, "package org.hibernate.criterion does not exist");
        assertFailsWith(r, "class Criteria");
    }

    /** `java.util.Base64` replaces it. */
    @Test
    void trap11_sunMiscBase64EncoderIsRemoved() throws Exception {
        assertFailsWith(Snippets.compile("T11Base64"), "class BASE64Encoder");
    }

    /** Spring Security 6 removed the base class. */
    @Test
    void trap16_webSecurityConfigurerAdapterIsRemoved() throws Exception {
        assertFailsWith(Snippets.compile("T16Security"), "class WebSecurityConfigurerAdapter");
    }
}
