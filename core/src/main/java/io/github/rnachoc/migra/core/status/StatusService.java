package io.github.rnachoc.migra.core.status;

import org.springframework.stereotype.Service;

@Service
public class StatusService {

    static final String SERVICE_NAME = "migra-core";
    static final int CURRENT_PHASE = 0;

    public ServiceStatus current() {
        return new ServiceStatus(SERVICE_NAME, CURRENT_PHASE);
    }
}
