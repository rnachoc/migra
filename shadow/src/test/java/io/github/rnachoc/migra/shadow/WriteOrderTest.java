package io.github.rnachoc.migra.shadow;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests when the order of two requests is not known.
 *
 * @author Ignacio Rodriguez Caro
 */
class WriteOrderTest {

    private final WriteOrder order = new WriteOrder();
    private final List<Boolean> uncertain = new ArrayList<>();

    /** Requests one after the other have a clear order, and so have reads at the same time. */
    @Test
    void knowsTheOrderWithoutOverlap() {
        order.end(order.start(true), uncertain::add);
        WriteOrder.Start first = order.start(false);
        WriteOrder.Start second = order.start(false);
        order.end(first, uncertain::add);
        order.end(second, uncertain::add);
        order.end(order.start(true), uncertain::add);

        assertEquals(List.of(false, false, false, false), uncertain);
    }

    /** A read is not certain when a write started before its end. The write itself is. */
    @Test
    void noticesAWriteDuringARead() {
        WriteOrder.Start read = order.start(false);
        WriteOrder.Start write = order.start(true);
        order.end(write, uncertain::add);
        order.end(read, uncertain::add);

        assertEquals(List.of(false, true), uncertain);
    }

    /** A read is not certain when a write was going on at its start. */
    @Test
    void noticesAReadDuringAWrite() {
        WriteOrder.Start write = order.start(true);
        WriteOrder.Start read = order.start(false);
        order.end(read, uncertain::add);
        order.end(write, uncertain::add);

        assertEquals(List.of(true, false), uncertain);
    }

    /** Two writes at the same time make both uncertain. */
    @Test
    void noticesTwoWrites() {
        WriteOrder.Start first = order.start(true);
        WriteOrder.Start second = order.start(true);
        order.end(first, uncertain::add);
        order.end(second, uncertain::add);

        assertEquals(List.of(true, true), uncertain);
    }
}
