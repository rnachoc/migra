package io.github.rnachoc.migra.core.status;

import org.springframework.stereotype.Service;

/**
 * Knows the name of this service and the project phase that it implements.
 *
 * @author Ignacio Rodriguez Caro
 */
@Service
public class StatusService {

    static final String SERVICE_NAME = "migra-core";
    static final int CURRENT_PHASE = 0;

    /** Returns the status, which is fixed in the code. */
    public ServiceStatus current() {
        return new ServiceStatus(SERVICE_NAME, CURRENT_PHASE);
    }
}
