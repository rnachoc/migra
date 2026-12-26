package io.github.rnachoc.migra.core.workflow;

import io.github.rnachoc.migra.core.run.PlannedStep;
import io.github.rnachoc.migra.core.run.RunStarter;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Starts the workflow of a run in Temporal.
 *
 * @author Ignacio Rodriguez Caro
 */
@Component
class TemporalRunStarter implements RunStarter {

    private final WorkflowClient client;
    private final int attempts;

    /** Spring passes the client and the budget of each step. */
    TemporalRunStarter(WorkflowClient client, @Value("${migra.attempts-per-step}") int attempts) {
        this.client = client;
        this.attempts = attempts;
    }

    @Override
    public void start(UUID run, String target, List<PlannedStep> steps) {
        MigrationWorkflow workflow = client.newWorkflowStub(MigrationWorkflow.class, WorkflowOptions.newBuilder()
                .setWorkflowId("run-" + run).setTaskQueue(TemporalConfiguration.QUEUE).build());
        WorkflowClient.start(workflow::migrate, new MigrationRequest(run, target, steps, attempts));
    }
}
