package probe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

/** Traps 9, 10, 12, 13, 14 on JDK 25: the same legacy file compiles and behaves differently. */
class JdkRuntimeTrapsTest {

    static final byte[] CP1252_NUNEZ = {0x4E, 0x75, (byte) 0xF1, 0x65, 0x7A};

    private static Object call(String snippet, String method, Class<?>[] types, Object... args) throws Throwable {
        Snippets.Result r = Snippets.compile(snippet);
        assertTrue(r.ok(), r::toString);
        try {
            return r.load(snippet).getMethod(method, types).invoke(null, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    @Test
    void trap09_defaultCharsetIsUtf8AndTheUploadIsCorrupted() throws Throwable {
        assertEquals("UTF-8", Charset.defaultCharset().name());
        assertEquals("Nu\uFFFDez", call("T09CsvRead", "firstLine", new Class<?>[] {byte[].class}, CP1252_NUNEZ));
    }

    @Test
    void trap10_spanishReportUsesCldrLocaleData() throws Throwable {
        Object line = call("T10SpanishReport", "line", new Class<?>[] {int.class, int.class, int.class, double.class},
                2026, 9, 15, 1234.5);
        assertEquals("mar 15 sept 2026 | 1.234,50\u00a0\u20ac", line);
    }

    @Test
    void trap12_deepReflectionIntoArrayListIsDenied() {
        assertThrows(java.lang.reflect.InaccessibleObjectException.class,
                () -> call("T12Capacity", "capacity", new Class<?>[] {ArrayList.class}, new ArrayList<String>(25)));
    }

    @Test
    void trap13_nashornIsGone() throws Throwable {
        assertNull(call("T13Discount", "engine", new Class<?>[0]));
    }

    @Test
    void trap14_installingASecurityManagerThrows() {
        assertThrows(UnsupportedOperationException.class, () -> call("T14NoExit", "install", new Class<?>[0]));
    }
}
