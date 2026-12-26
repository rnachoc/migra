package io.github.rnachoc.migra.core.workflow;

import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

/**
 * Walks the plan of one application, step by step.
 *
 * @author Ignacio Rodriguez Caro
 */
@WorkflowInterface
public interface MigrationWorkflow {

    /** Runs every step that can run and ends when each one has a result. */
    @WorkflowMethod
    void migrate(MigrationRequest request);
}
