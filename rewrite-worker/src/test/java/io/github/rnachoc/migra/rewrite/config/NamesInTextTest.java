package io.github.rnachoc.migra.rewrite.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Checks which parts of a text count as names of classes or packages.
 *
 * @author Ignacio Rodriguez Caro
 */
class NamesInTextTest {

    /** Names are found inside markup, properties and code, and cut after the class. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            <bean class="com.example.Orders"/>             | com.example.Orders
            job=com.example.Job.run                        | com.example.Job
            class com.example.Outer$Inner                  | com.example.Outer$Inner
            javax.servlet.error.status_code                | javax.servlet.error.status_code
            com.example.A,com.example.B                    | com.example.A,com.example.B
            """)
    void findsNames(String text, String expected) {
        assertEquals(List.of(expected.split(",")), NamesInText.find(text));
    }

    /** Addresses, paths, versions and single words are not names. */
    @ParameterizedTest
    @CsvSource({"http://www.springframework.org/schema", "WEB-INF/pages/home.jsp", "1.2.3", "word", "user@example.com",
        "Title.case.Name"})
    void leavesOutWhatIsNotAName(String text) {
        assertEquals(List.of(), NamesInText.find(text));
    }

    /** A text made to be slow, or to fill the stack, is read in one pass. */
    @Test
    void readsLongTextsOnce() {
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            assertEquals(1, NamesInText.find("a" + ".a".repeat(500_000)).size());
            assertEquals(List.of(), NamesInText.find("a".repeat(1_000_000)));
            assertEquals(1, NamesInText.find("a." + "a".repeat(1_000_000)).size());
        });
    }
}
