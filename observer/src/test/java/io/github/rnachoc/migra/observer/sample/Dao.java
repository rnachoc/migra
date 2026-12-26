package io.github.rnachoc.migra.observer.sample;

import java.util.List;

/**
 * An interface whose type comes from the one that extends it.
 *
 * @author Ignacio Rodriguez Caro
 */
public interface Dao<T> {

    /** Finds an object. */
    T find(Long id);

    /** Finds some objects. */
    List<T> search(String text, int first);

    /** Counts the objects. */
    long count();

    /** Stores an object. */
    void save(T value);
}
