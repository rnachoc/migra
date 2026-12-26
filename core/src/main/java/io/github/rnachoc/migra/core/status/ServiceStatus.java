package io.github.rnachoc.migra.core.status;

/**
 * What the status endpoint answers.
 *
 * @param service name of the service
 * @param phase   project phase that the service implements
 * @author Ignacio Rodriguez Caro
 */
public record ServiceStatus(String service, int phase) {
}
