package io.github.rnachoc.migra.observer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import io.github.rnachoc.migra.observer.sample.Item;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.junit.Test;

/**
 * Tests the values that go into a call and the Java code for them.
 *
 * @author Ignacio Rodriguez Caro
 */
public class ArgumentTest {

    private final Observed observed = new Observed(Item.class.getPackage().getName());
    private final Imports imports = new Imports(Item.class);

    /** Has parameters whose types the test needs. */
    public void parameters(List<Item> items, List<String> texts, Map<String, String> values) {
    }

    /** Returns the argument for a parameter of the method above. */
    private Argument generic(int index) throws NoSuchMethodException {
        java.lang.reflect.Method method = getClass().getMethod("parameters", List.class, List.class, Map.class);
        return Argument.of(method.getParameterTypes()[index], method.getGenericParameterTypes()[index], 1, observed);
    }

    /** Writes literals that the compiler reads as the same type. */
    @Test
    public void writesLiterals() {
        assertEquals("\"a\\\"\\\\\\n\\r\\t\\u00f1\"", Argument.literal("a\"\\\n\r\t\u00f1", imports));
        assertEquals("Observed.letters(20)", Argument.literal(Observed.letters(20), imports));
        assertEquals("'a'", Argument.literal('a', imports));
        assertEquals("new BigDecimal(\"1.50\")", Argument.literal(new BigDecimal("1.50"), imports));
        assertEquals("new BigInteger(\"7\")", Argument.literal(BigInteger.valueOf(7), imports));
        assertEquals("5L", Argument.literal(5L, imports));
        assertEquals("1.5f", Argument.literal(1.5f, imports));
        assertEquals("(short) 2", Argument.literal((short) 2, imports));
        assertEquals("(byte) 2", Argument.literal((byte) 2, imports));
        assertEquals("true", Argument.literal(true, imports));
    }

    /** Writes a missing value with its type, because a method can have the same name with other types. */
    @Test
    public void writesNullWithItsType() {
        Argument text = Argument.of(String.class, String.class, 1, observed).with(Argument.SELF, null);

        assertEquals("(String) null", text.code(imports));
        assertNull(text.make(observed));
    }

    /** Changes a property of the object in a list. */
    @Test
    public void makesAListWithOneObject() throws NoSuchMethodException {
        Argument items = generic(0).with("code", "x");

        assertEquals("Collections.singletonList(observed.bean(Item.class, \"code\", \"x\"))", items.code(imports));
        Item expected = new Item();
        expected.setCode("x");
        assertEquals(Collections.singletonList(expected), items.make(observed));
        assertEquals("[active, code, id, price]", items.slots().keySet().toString());
    }

    /** Uses a typical value for other types, and gives up when there is none. */
    @Test
    public void knowsWhatItCannotMake() throws NoSuchMethodException {
        assertEquals("observed.value(Date.class)", Argument.of(Date.class, Date.class, 1, observed).code(imports));
        assertNull(generic(1));
        assertNull(generic(2));
        assertNull(Argument.of(Object.class, Object.class, 1, observed));
    }

    /** Imports a class once, and writes the package when two classes have the same short name. */
    @Test
    public void importsClasses() {
        assertEquals("Item", imports.name(Item.class));
        assertEquals("Date", imports.name(Date.class));
        assertEquals("java.sql.Date", imports.name(java.sql.Date.class));
        assertEquals("int", imports.name(int.class));
        assertEquals("String", imports.name(String.class));
        assertEquals("import java.util.Date;\nimport org.junit.Test;\n", imports.lines("org.junit.Test"));
    }
}
