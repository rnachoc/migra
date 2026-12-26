package io.github.rnachoc.migra.core.status;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * The status without starting Spring.
 *
 * @author Ignacio Rodriguez Caro
 */
class StatusServiceTest {

    /** The values of phase 0. */
    @Test
    void reportsServiceNameAndPhaseZero() {
        ServiceStatus status = new StatusService().current();

        assertThat(status.service()).isEqualTo("migra-core");
        assertThat(status.phase()).isZero();
    }
}
