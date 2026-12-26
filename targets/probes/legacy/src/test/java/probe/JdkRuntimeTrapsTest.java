package probe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import snippets.T09CsvRead;
import snippets.T10SpanishReport;
import snippets.T12Capacity;
import snippets.T13Discount;
import snippets.T14NoExit;

/**
 * Traps 9, 10, 12, 13, 14 on JDK 8.
 *
 * @author Ignacio Rodriguez Caro
 */
public class JdkRuntimeTrapsTest {

    /** "Nuñez" in Windows-1252: 0xF1 is the letter n with tilde. */
    static final byte[] CP1252_NUNEZ = {0x4E, 0x75, (byte) 0xF1, 0x65, 0x7A};

    /** The pom.xml gives the tests the charset of the old Windows server. */
    @Test
    public void trap09_defaultCharsetIsWindows1252AndReadsTheUpload() throws Exception {
        assertEquals("windows-1252", Charset.defaultCharset().name());
        assertEquals("Nu\u00f1ez", T09CsvRead.firstLine(CP1252_NUNEZ));
    }

    /** The month is `sep`, and a normal space comes before the euro sign. */
    @Test
    public void trap10_spanishReportUsesJreLocaleData() {
        assertEquals("mar 15 sep 2026 | 1.234,50 \u20ac", T10SpanishReport.line(2026, 9, 15, 1234.5));
    }

    /** JDK 8 lets any code open the private field. */
    @Test
    public void trap12_deepReflectionIntoArrayListWorks() throws Exception {
        assertEquals(25, T12Capacity.capacity(new ArrayList<String>(25)));
    }

    /** The JDK has a JavaScript engine. */
    @Test
    public void trap13_nashornEvaluatesTheDiscountRule() throws Exception {
        assertNotNull(T13Discount.engine());
        assertEquals(90.0, ((Number) T13Discount.apply("price * 0.9", 100.0)).doubleValue(), 0.0);
    }

    /** The thread name starts with `brisa-job`, so the exit becomes an exception. */
    @Test
    public void trap14_securityManagerBlocksExitFromJobThreads() throws Exception {
        final AtomicReference<Throwable> seen = new AtomicReference<Throwable>();
        T14NoExit.install();
        try {
            Thread job = new Thread(new Runnable() {
                /** Tries to stop the JVM and keeps the exception. */
                @Override
                public void run() {
                    try {
                        System.exit(3);
                    } catch (SecurityException e) {
                        seen.set(e);
                    }
                }
            }, "brisa-job-1");
            job.start();
            job.join();
        } finally {
            T14NoExit.uninstall();
        }
        assertTrue(seen.get() instanceof SecurityException);
    }
}
