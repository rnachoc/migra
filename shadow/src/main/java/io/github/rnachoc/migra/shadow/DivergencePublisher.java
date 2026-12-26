package io.github.rnachoc.migra.shadow;

/**
 * Tells other systems about divergences.
 *
 * @author Ignacio Rodriguez Caro
 */
interface DivergencePublisher extends AutoCloseable {

    /** Publishes one divergence. It does not wait for the result. */
    void publish(Divergence divergence);

    /** Returns how many could not be published. */
    long failures();

    @Override
    void close();
}
