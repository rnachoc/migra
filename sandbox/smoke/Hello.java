/**
 * The smallest program that shows which JDK compiled and ran it. `sandbox/smoke-test.sh` uses it.
 *
 * @author Ignacio Rodriguez Caro
 */
public class Hello {
    /** Prints the Java version, which the smoke test compares. */
    public static void main(String[] args) {
        System.out.println("hello from java " + System.getProperty("java.specification.version"));
    }
}
