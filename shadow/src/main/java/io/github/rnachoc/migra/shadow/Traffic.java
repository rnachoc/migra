package io.github.rnachoc.migra.shadow;

import java.util.List;
import java.util.Map;

/**
 * What the proxy saw until now.
 *
 * @param requests        requests that the old version answered
 * @param compared        requests whose two answers were compared
 * @param different       compared requests with another answer
 * @param uncertain       those of them that overlapped with a write. They are not in {@code different}
 * @param notMirrored     requests that the new version did not get, because the queue was full or a body too big
 * @param outOfSync       whether one of those was a write, so that the two databases are not the same any more, or the
 *                        comparison failed
 * @param pending         requests that wait for the new version
 * @param unpublished     divergences that did not reach Kafka
 * @param operations      operations of the old version
 * @param usedOperations  how often each one was compared, for the ones that somebody used
 * @param differentByName how many different answers each operation has
 * @author Ignacio Rodriguez Caro
 */
record Traffic(long requests, long compared, long different, long uncertain, long notMirrored, boolean outOfSync,
               long pending, long unpublished, List<String> operations, Map<String, Long> usedOperations,
               Map<String, Long> differentByName) {

    /** Returns the operations that nobody used. */
    List<String> unusedOperations() {
        return operations.stream().filter(name -> !usedOperations.containsKey(name)).toList();
    }

    /** Returns the share of the operations that somebody used, in percent. */
    long usedPercent() {
        return operations.isEmpty() ? 0 : 100 * (operations.size() - unusedOperations().size()) / operations.size();
    }
}
