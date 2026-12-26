package io.github.rnachoc.migra.rewrite.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Checks the order of versions.
 *
 * @author Ignacio Rodriguez Caro
 */
class VersionsTest {

    /** Numbers are compared as numbers, and a missing part counts as 0. */
    @ParameterizedTest
    @CsvSource({
        "4.3.30.RELEASE, 5.3, true",
        "5.3.0, 5.3, false",
        "5.3, 5.3.0, false",
        "5.10, 5.3, false",
        "2.22.0, 2.22.0, false",
        "2.22.0-M1, 2.22.0, false",
        "0.7.7.201606060606, 0.8.14, true",
        "0.8.6, 0.8.14, true",
        "99999999999999999999, 1, true",
        "'', 1, true",
    })
    void comparesByNumbers(String version, String than, boolean older) {
        assertEquals(older, Versions.older(version, than));
    }
}
