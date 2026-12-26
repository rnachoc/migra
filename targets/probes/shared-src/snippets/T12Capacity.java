package snippets;

import java.lang.reflect.Field;
import java.util.ArrayList;

/**
 * Trap 12: deep reflection into a JDK class (JEP 403).
 *
 * @author Ignacio Rodriguez Caro
 */
public final class T12Capacity {

    /** There are no instances: every method is static. */
    private T12Capacity() {
    }

    /** Returns the size of the array inside the list, which has no public method. */
    public static int capacity(ArrayList<?> list) throws Exception {
        Field field = ArrayList.class.getDeclaredField("elementData");
        field.setAccessible(true);
        return ((Object[]) field.get(list)).length;
    }
}
