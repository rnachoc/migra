package io.github.rnachoc.migra.core.workflow;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowClientOptions;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.serviceclient.WorkflowServiceStubsOptions;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The connection to Temporal and the worker that runs the workflows in this process.
 *
 * @author Ignacio Rodriguez Caro
 */
@Configuration(proxyBeanMethods = false)
class TemporalConfiguration {

    /** Where the workflows and activities of the migrations wait. */
    static final String QUEUE = "migra";

    /** Prepares the connection. It connects with the first call, so the service starts without Temporal. */
    @Bean(destroyMethod = "shutdown")
    WorkflowServiceStubs temporalService(@Value("${migra.temporal.address}") String address) {
        return WorkflowServiceStubs.newServiceStubs(
                WorkflowServiceStubsOptions.newBuilder().setTarget(address).build());
    }

    /** Creates the client for one namespace. */
    @Bean
    WorkflowClient temporalClient(WorkflowServiceStubs service, @Value("${migra.temporal.namespace}") String namespace) {
        return WorkflowClient.newInstance(service, WorkflowClientOptions.newBuilder().setNamespace(namespace).build());
    }

    /** Creates the worker. {@link WorkerLifecycle} starts it. */
    @Bean
    WorkerFactory temporalWorkers(WorkflowClient client, StepTools tools, JournalActivities journal) {
        WorkerFactory factory = WorkerFactory.newInstance(client);
        Worker worker = factory.newWorker(QUEUE);
        worker.registerWorkflowImplementationTypes(MigrationWorkflowImpl.class);
        worker.registerActivitiesImplementations(tools, journal);
        return factory;
    }
}
