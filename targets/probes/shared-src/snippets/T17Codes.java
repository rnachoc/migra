package snippets;

import org.apache.commons.lang.StringUtils;

/**
 * Trap 17: family code validation with commons-lang StringUtils.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class T17Codes {

    /** There are no instances: every method is static. */
    private T17Codes() {
    }

    /** Tells whether the code has only letters. */
    public static boolean validFamilyCode(String code) {
        return StringUtils.isAlpha(code);
    }
}
