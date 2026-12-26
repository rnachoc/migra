package probe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Traps 4, 5, 17, 18 on Spring Framework 7.1, commons-lang3 and java.time.
 *
 * @author Ignacio Rodriguez Caro
 */
class LibraryTrapsTest {

    /** Compiles the controller with Spring 7 and serves it without a server. */
    private static MockMvc mvc() throws Exception {
        Snippets.Result r = Snippets.compile("T04OrdersController");
        assertTrue(r.ok(), r::toString);
        return MockMvcBuilders.standaloneSetup(r.load("T04OrdersController").getConstructor().newInstance()).build();
    }

    /** Only the exact path is found. */
    @Test
    void trap04_trailingSlashNoLongerMatches() throws Exception {
        MockMvc mvc = mvc();
        mvc.perform(get("/orders")).andExpect(status().isOk());
        mvc.perform(get("/orders/")).andExpect(status().isNotFound());
    }

    /** The suffix is a part of the path. */
    @Test
    void trap05_suffixPatternNoLongerMatches() throws Exception {
        mvc().perform(get("/orders.json")).andExpect(status().isNotFound());
    }

    /** Version 3 of the library changed the answer, and the code still compiles. */
    @Test
    void trap17_isAlphaRejectsTheEmptyStringAfterThePackageRename() throws Exception {
        Snippets.Result r = Snippets.compile(Snippets.LANG3, "T17Codes");
        assertTrue(r.ok(), r::toString);
        assertFalse((Boolean) r.load("T17Codes").getMethod("validFamilyCode", String.class).invoke(null, ""));
    }

    /** Naive rewrite (not mechanical): Joda "xxxx-'W'ww" to java.time "YYYY-'W'ww", same locale. */
    @Test
    void trap18_javaTimeWeekDependsOnTheLocale() {
        DateTimeFormatter naive = DateTimeFormatter.ofPattern("YYYY-'W'ww", Locale.US);
        assertEquals("2027-W01", naive.format(LocalDate.of(2027, 1, 1)));
        DateTimeFormatter france = DateTimeFormatter.ofPattern("YYYY-'W'ww", Locale.FRANCE);
        assertEquals("2026-W53", france.format(LocalDate.of(2027, 1, 1)));
    }
}
