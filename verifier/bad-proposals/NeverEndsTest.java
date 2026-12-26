import org.junit.Test;

/**
 * Waits forever.
 *
 * @author Ignacio Rodriguez Caro
 */
public class NeverEndsTest {

    /** Sleeps. */
    @Test
    public void waits() throws InterruptedException {
        Thread.sleep(Long.MAX_VALUE);
    }
}
