package io.github.rnachoc.migra.core.run;

import io.github.rnachoc.migra.core.audit.AuditEntry;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The runs over HTTP. {@code security.SecurityConfiguration} says which role may call what.
 *
 * @author Ignacio Rodriguez Caro
 */
@RestController
@RequestMapping("/api/v1/runs")
class RunController {

    private final RunService service;

    /** Spring passes the service. */
    RunController(RunService service) {
        this.service = service;
    }

    /**
     * What a caller sends to start a run.
     *
     * @param target name of an application that has a plan
     */
    record StartRequest(String target) {
    }

    /** Starts a run and answers before it ends. */
    @PostMapping
    ResponseEntity<Run> start(@RequestBody StartRequest request, Principal caller) {
        if (request.target() == null) {
            throw new IllegalArgumentException("target is missing");
        }
        return ResponseEntity.accepted().body(service.start(request.target(), caller.getName()));
    }

    /** Lists the newest runs. */
    @GetMapping
    List<Run> list() {
        return service.list();
    }

    /** Returns a run with its steps and decisions. */
    @GetMapping("/{id}")
    RunDetails get(@PathVariable UUID id) {
        return service.get(id);
    }

    /** Returns what is behind the numbers of an attempt, for the console. */
    @GetMapping("/{id}/steps/{step}/attempts/{attempt}/evidence")
    Evidence evidence(@PathVariable UUID id, @PathVariable String step, @PathVariable int attempt) {
        return service.evidence(id, step, attempt);
    }

    /** Returns the audit log of a run. The next page starts after the last {@code seq} of this one. */
    @GetMapping("/{id}/audit")
    List<AuditEntry> audit(@PathVariable UUID id, @RequestParam(defaultValue = "0") long after) {
        return service.audit(id, after);
    }

    /** Answers 404. */
    @ExceptionHandler
    ProblemDetail notFound(RunService.NotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    /** Answers 400. The messages are written in this package and have no input in them. */
    @ExceptionHandler
    ProblemDetail badRequest(IllegalArgumentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    /** Answers 503. */
    @ExceptionHandler
    ProblemDetail unavailable(RunService.EngineUnavailableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    }
}
