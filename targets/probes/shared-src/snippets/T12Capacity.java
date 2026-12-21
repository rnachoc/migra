package snippets;

import java.lang.reflect.Field;
import java.util.ArrayList;

/** Trap 12: deep reflection into a JDK class (JEP 403). */
public final class T12Capacity {

    private T12Capacity() {
    }

    public static int capacity(ArrayList<?> list) throws Exception {
        Field field = ArrayList.class.getDeclaredField("elementData");
        field.setAccessible(true);
        return ((Object[]) field.get(list)).length;
    }
}
