import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Expects something that the application does not do.
 *
 * @author Ignacio Rodriguez Caro
 */
public class AlwaysFailsTest {

    /** Expects a wrong sum. */
    @Test
    public void wrong() {
        assertEquals(5, 2 + 2);
    }
}
