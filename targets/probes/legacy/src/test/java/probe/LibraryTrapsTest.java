package probe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import snippets.T04OrdersController;
import snippets.T17Codes;
import snippets.T18Weeks;

/**
 * Traps 4, 5, 17, 18 on Spring 4.3, commons-lang 2.6 and Joda-Time.
 *
 * @author Ignacio Rodriguez Caro
 */
public class LibraryTrapsTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new T04OrdersController()).build();

    /** Spring 4 finds `/orders` for `/orders/`. */
    @Test
    public void trap04_trailingSlashMatches() throws Exception {
        mvc.perform(get("/orders/")).andExpect(status().isOk());
    }

    /** Spring 4 finds `/orders` for `/orders.json`. */
    @Test
    public void trap05_suffixPatternMatches() throws Exception {
        mvc.perform(get("/orders.json")).andExpect(status().isOk());
    }

    /** This is what version 2 of the library does. */
    @Test
    public void trap17_isAlphaAcceptsTheEmptyString() {
        assertTrue(T17Codes.validFamilyCode(""));
    }

    /** January 1, 2027 belongs to week 53 of 2026. */
    @Test
    public void trap18_jodaWeekIsIsoWhateverTheLocale() {
        assertEquals("2026-W53", T18Weeks.label(2027, 1, 1));
    }
}
