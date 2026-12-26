import org.junit.Test;

/**
 * Has an error of syntax, so the compiler does not even look at the other classes.
 *
 * @author Ignacio Rodriguez Caro
 */
public class DoesNotCompileTest {

    /** Is not finished. */
    @Test
    public void broken() {
        int value = ;
    }
}
