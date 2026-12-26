package io.github.rnachoc.migra.observer.sample;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A service with the kinds of behavior that the observer has to find.
 *
 * @author Ignacio Rodriguez Caro
 */
public class ItemService {

    private static final int LONGEST_CODE = 12;
    private static int calls;

    private ItemDao itemDao;
    private Object connection;

    /** Stores an item with a code that is not too long. */
    public Item create(Item item) {
        if (item.getCode() == null) {
            throw new IllegalArgumentException("code is required");
        }
        if (item.getCode().length() > LONGEST_CODE) {
            throw new IllegalArgumentException("code is too long");
        }
        itemDao.save(item);
        return item;
    }

    /** Returns the codes of the items after a position. */
    public List<String> codes(String text, int first) {
        List<String> codes = new ArrayList<String>();
        for (Item item : itemDao.search(text, first * 10)) {
            codes.add(item.getCode());
        }
        return codes;
    }

    /** Only accepts a date. */
    public String year(String date) {
        if (!date.matches("\\d{4}-\\d{2}-\\d{2}")) {
            throw new IllegalArgumentException("not a date: " + date);
        }
        return date.substring(0, 4);
    }

    /** Changes its argument and gives nothing back. */
    public void close(Item item) {
        item.setActive(false);
    }

    /** Counts the bytes of a stream. */
    public int size(InputStream in) throws IOException {
        int size = 0;
        while (in.read() >= 0) {
            size++;
        }
        return size;
    }

    /** Gives another answer each time. */
    public int unstable() {
        return ++calls;
    }

    /** Gives an object without a description. */
    public Object address() {
        return new Object();
    }

    /** Ends the process. */
    public void stop() {
        System.exit(3);
    }

    /** Ends the process only when it is asked to. */
    public String run(boolean broken) {
        if (broken) {
            System.exit(3);
        }
        return "OK";
    }

    /** Needs a connection that only the running application has. */
    public String load(String name) {
        return connection.toString() + name;
    }

    /** Never ends. */
    public void hang() throws InterruptedException {
        Thread.sleep(Long.MAX_VALUE);
    }

    /** Has a parameter that the observer cannot make. */
    public int read(Map<String, String> values) {
        return values.size();
    }

    /** Is not part of the public behavior. */
    void hidden() {
        throw new IllegalStateException();
    }
}
