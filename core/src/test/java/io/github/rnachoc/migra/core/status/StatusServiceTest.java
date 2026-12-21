package io.github.rnachoc.migra.core.status;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class StatusServiceTest {

    @Test
    void reportsServiceNameAndPhaseZero() {
        ServiceStatus status = new StatusService().current();

        assertThat(status.service()).isEqualTo("migra-core");
        assertThat(status.phase()).isZero();
    }
}
