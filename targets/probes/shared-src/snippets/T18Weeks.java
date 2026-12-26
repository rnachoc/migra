package snippets;

import java.util.Locale;
import org.joda.time.LocalDate;
import org.joda.time.format.DateTimeFormat;

/**
 * Trap 18: week label for the carrier feed with Joda-Time.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class T18Weeks {

    /** There are no instances: every method is static. */
    private T18Weeks() {
    }

    /** Returns the ISO year and week, such as `2026-W53`. */
    public static String label(int year, int month, int day) {
        return DateTimeFormat.forPattern("xxxx-'W'ww").withLocale(Locale.US).print(new LocalDate(year, month, day));
    }
}
