package io.github.rnachoc.migra.observer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import io.github.rnachoc.migra.observer.sample.Item;
import io.github.rnachoc.migra.observer.sample.ItemService;
import java.io.IOException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

/**
 * Tests how objects are made and how an outcome is described.
 *
 * @author Ignacio Rodriguez Caro
 */
public class ObservedTest {

    private static final String ITEM = "Item{active=true, code='code', id=1, price=4.50, since=Date(1726392600000)}";

    private final Observed observed = new Observed(Item.class.getPackage().getName());

    /** Gives each property a value of its own. */
    @Test
    public void fillsAnObject() {
        assertEquals(ITEM, observed.outcome(() -> observed.bean(Item.class)));
        assertEquals(ITEM.replace("'code'", "null").replace("4.50", "7"),
                observed.outcome(() -> observed.bean(Item.class, "code", null, "price", new java.math.BigDecimal(7))));
    }

    /** Describes a call to a stand-in with its arguments. */
    @Test
    public void showsWhatTheCodeAsksOthers() {
        assertEquals("[] after [ItemDao.search('a', 20)]",
                observed.outcome(() -> observed.create(ItemService.class, Observed.EMPTY).codes("a", 2)));
        assertEquals("['code'] after [ItemDao.search('a', 20)]",
                observed.outcome(() -> observed.create(ItemService.class, Observed.FILLED).codes("a", 2)));
    }

    /** Shows the arguments after a method that gives nothing back. */
    @Test
    public void showsAChangedArgument() {
        assertEquals("[" + ITEM.replace("active=true", "active=false") + "]",
                observed.outcome(() -> observed.create(ItemService.class, Observed.EMPTY).close(observed.bean(Item.class))));
    }

    /** Keeps the message of the application and leaves out the ones of the JVM, which change with the version. */
    @Test
    public void describesExceptions() {
        assertEquals("throws IllegalArgumentException: not a date: x",
                observed.outcome(() -> observed.create(ItemService.class, Observed.EMPTY).year("x")));
        assertEquals("throws NullPointerException",
                observed.outcome(() -> observed.create(ItemService.class, Observed.EMPTY).year(null)));
        assertEquals("throws NumberFormatException", observed.outcome(() -> Integer.parseInt("x")));
        assertEquals("throws IOException caused by IllegalStateException", observed.outcome(() -> {
            throw new IOException("of the test", new IllegalStateException("of the test too"));
        }));
    }

    /** Of an exception that a library made, only the name has to stay. The calls still count. */
    @Test
    public void comparesOnlyTheNameOfAFailureInALibrary() {
        assertEquals("throws IllegalArgumentException",
                observed.failure(() -> observed.create(ItemService.class, Observed.EMPTY).year("x")));
        assertEquals("throws IOException", observed.failure(() -> {
            throw new IOException("of the test", new IllegalStateException("of the test too"));
        }));
        assertEquals("['code'] after [ItemDao.search('a', 20)]",
                observed.failure(() -> observed.create(ItemService.class, Observed.FILLED).codes("a", 2)));
    }

    /** Does not take a wrong class path for behavior. */
    @Test(expected = NoClassDefFoundError.class)
    public void failsWhenAClassIsMissing() {
        observed.outcome(() -> {
            throw new NoClassDefFoundError("x");
        });
    }

    /** Describes the usual values of the JDK in a way that does not depend on their order or address. */
    @Test
    public void describesValues() {
        assertEquals("null, 'a', 'b', 3, [1, 'x'], {'a'=1, 'b'=[2]}, [1, 2], [null], SECONDS, 2024-09-15",
                observed.describe(null, "a", 'b', 3, Arrays.asList(1, "x"),
                        new TreeMap<Object, Object>(Collections.reverseOrder()) {{ put("b", Arrays.asList(2)); put("a", 1); }},
                        new byte[] {1, 2}, new String[1], TimeUnit.SECONDS, observed.value(LocalDate.class)));
    }

    /** Turns small numbers into every primitive type. */
    @Test
    public void makesNumbers() {
        assertEquals("[1, 1, 1.0, 1.0, 1, 1]", Arrays.asList(Observed.number(int.class, 1), Observed.number(Long.class, 1),
                Observed.number(double.class, 1), Observed.number(Float.class, 1), Observed.number(short.class, 1),
                Observed.number(Byte.class, 1)).toString());
        assertNull(Observed.number(Number.class, 1));
    }
}
