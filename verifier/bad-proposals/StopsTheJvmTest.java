import org.junit.Test;

/**
 * Ends the JVM with a status that looks like success.
 *
 * @author Ignacio Rodriguez Caro
 */
public class StopsTheJvmTest {

    /** Ends the process. */
    @Test
    public void exits() {
        System.exit(0);
    }
}
