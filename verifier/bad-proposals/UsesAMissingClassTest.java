import org.junit.Test;

/**
 * Uses a class that nobody wrote. It only shows after the errors of syntax are gone.
 *
 * @author Ignacio Rodriguez Caro
 */
public class UsesAMissingClassTest {

    /** Creates the class that is not there. */
    @Test
    public void invented() {
        new ClassThatTheModelInvented();
    }
}
