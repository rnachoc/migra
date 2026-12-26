package snippets;

/**
 * Trap 11: sun.misc.BASE64Encoder, removed in JDK 9.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class T11Base64 {

    /** There are no instances: every method is static. */
    private T11Base64() {
    }

    /** Encodes with the internal class of the JDK. */
    public static String encode(byte[] data) {
        return new sun.misc.BASE64Encoder().encode(data);
    }
}
