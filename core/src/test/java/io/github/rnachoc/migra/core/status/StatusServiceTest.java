package io.github.rnachoc.migra.core.status;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * The status without starting Spring.
 *
 * @author Ignacio Rodriguez Caro
 */
class StatusServiceTest {

    /** The values of this phase. */
    @Test
    void reportsServiceNameAndPhase() {
        ServiceStatus status = new StatusService().current();

        assertThat(status.service()).isEqualTo("migra-core");
        assertThat(status.phase()).isEqualTo(9);
    }
}
