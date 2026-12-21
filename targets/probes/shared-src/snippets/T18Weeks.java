package snippets;

import java.util.Locale;
import org.joda.time.LocalDate;
import org.joda.time.format.DateTimeFormat;

/** Trap 18: week label for the carrier feed with Joda-Time. */
public final class T18Weeks {

    private T18Weeks() {
    }

    public static String label(int year, int month, int day) {
        return DateTimeFormat.forPattern("xxxx-'W'ww").withLocale(Locale.US).print(new LocalDate(year, month, day));
    }
}
