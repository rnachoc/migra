package io.github.rnachoc.migra.core.status;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Phase 0 placeholder: reports which service answers and which project phase it implements.
 * Real endpoints (runs, steps, evidence) arrive in phase 7.
 *
 * @author Ignacio Rodriguez Caro
 */
@RestController
@RequestMapping("/api/v1/status")
public class StatusController {

    private final StatusService statusService;

    /** Spring passes the service. */
    public StatusController(StatusService statusService) {
        this.statusService = statusService;
    }

    /** Answers `GET /api/v1/status`. */
    @GetMapping
    public ServiceStatus status() {
        return statusService.current();
    }
}
