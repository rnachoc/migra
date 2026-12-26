package io.github.rnachoc.migra.core.workflow;

import io.temporal.worker.WorkerFactory;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Starts the worker as soon as Temporal answers and stops it with the service. Starting needs Temporal, so it happens
 * in the background and is tried again: a service that waits for its engine can still answer questions about runs.
 *
 * @author Ignacio Rodriguez Caro
 */
@Component
class WorkerLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(WorkerLifecycle.class);
    private static final int STOP_SECONDS = 10;

    private final WorkerFactory workers;

    /** Spring passes the worker. */
    WorkerLifecycle(WorkerFactory workers) {
        this.workers = workers;
    }

    /** Starts the worker if it is not running. */
    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.SECONDS)
    void startWhenPossible() {
        if (workers.isStarted()) {
            return;
        }
        try {
            workers.start();
            LOG.info("the workflow worker runs");
        } catch (RuntimeException e) {
            LOG.warn("Temporal does not answer yet: {}", e.getClass().getSimpleName());
        }
    }

    /** Stops the worker. Temporal gives its work to the next one. */
    @PreDestroy
    void stop() {
        workers.shutdownNow();
        workers.awaitTermination(STOP_SECONDS, TimeUnit.SECONDS);
    }
}
