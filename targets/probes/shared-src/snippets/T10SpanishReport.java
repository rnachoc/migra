package snippets;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Trap 10: Spanish date and money formatting with the JDK locale data (JEP 252).
 *
 * @author Ignacio Rodriguez Caro
 */
public final class T10SpanishReport {

    private static final Locale ES = new Locale("es", "ES");

    /** There are no instances: every method is static. */
    private T10SpanishReport() {
    }

    /** Returns a day and an amount, as the report shows them. */
    public static String line(int year, int month, int day, double amount) {
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"), ES);
        cal.clear();
        cal.set(year, month - 1, day);
        SimpleDateFormat date = new SimpleDateFormat("EEE dd MMM yyyy", ES);
        date.setTimeZone(TimeZone.getTimeZone("UTC"));
        return date.format(cal.getTime()) + " | " + NumberFormat.getCurrencyInstance(ES).format(amount);
    }
}
