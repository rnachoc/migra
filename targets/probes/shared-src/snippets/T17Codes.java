package snippets;

import org.apache.commons.lang.StringUtils;

/** Trap 17: family code validation with commons-lang StringUtils. */
public final class T17Codes {

    private T17Codes() {
    }

    public static boolean validFamilyCode(String code) {
        return StringUtils.isAlpha(code);
    }
}
