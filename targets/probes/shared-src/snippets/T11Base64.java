package snippets;

/** Trap 11: sun.misc.BASE64Encoder, removed in JDK 9. */
public final class T11Base64 {

    private T11Base64() {
    }

    public static String encode(byte[] data) {
        return new sun.misc.BASE64Encoder().encode(data);
    }
}
