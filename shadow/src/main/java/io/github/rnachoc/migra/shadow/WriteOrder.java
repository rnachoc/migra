package io.github.rnachoc.migra.shadow;

import java.util.function.Consumer;

/**
 * Notices when the old version worked on a request at the same time as on a write. Nobody knows which of the two its
 * database saw first, so the new version may see them in another order and give another good answer.
 *
 * @author Ignacio Rodriguez Caro
 */
final class WriteOrder {

    private long started;
    private int active;

    /**
     * What was going on when a request started.
     *
     * @param writes  whether the request is a write itself
     * @param started how many writes had started, this one included
     * @param overlap whether another write was going on
     */
    record Start(boolean writes, long started, boolean overlap) {
    }

    /** Notes the start of a request. */
    synchronized Start start(boolean writes) {
        boolean overlap = active > 0;
        if (writes) {
            started++;
            active++;
        }
        return new Start(writes, started, overlap);
    }

    /**
     * Notes that the old version answered, and does something before the next answer. So the order of what is done here
     * is the order of the answers.
     *
     * @param then gets whether the order of this request and a write is not known
     */
    synchronized void end(Start start, Consumer<Boolean> then) {
        if (start.writes()) {
            active--;
        }
        then.accept(start.overlap() || started > start.started());
    }
}
