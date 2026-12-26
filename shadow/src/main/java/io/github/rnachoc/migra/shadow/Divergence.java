package io.github.rnachoc.migra.shadow;

import java.util.List;

/**
 * A request that the two versions answer in different ways. It goes to other systems, so it has no data of a client: no
 * path, no user and no value.
 *
 * @param id         number of the request in this run of the proxy
 * @param operation  the operation, as the code declares it
 * @param uncertain  whether the request overlapped with a write, so that this may be no error
 * @param afterWrite whether a write before it had another status, so that this may only be a consequence
 * @param expected   status of the old version
 * @param actual     status of the new version, or 0 when it did not answer
 * @param places     where the answers are different
 * @author Ignacio Rodriguez Caro
 */
record Divergence(String id, String operation, boolean uncertain, boolean afterWrite, int expected, int actual,
                  List<String> places) {
}
