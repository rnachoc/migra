import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import org.junit.Test;

/**
 * Passes in one run and fails in the others, because it depends on what an earlier run left.
 *
 * @author Ignacio Rodriguez Caro
 */
public class PassesOnceTest {

    /** Can only create the file once. */
    @Test
    public void needsACleanDirectory() throws IOException {
        assertTrue(new File("passes-once.marker").createNewFile());
    }
}
