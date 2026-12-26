package io.github.rnachoc.migra.core;

import io.github.rnachoc.migra.core.event.Events;
import io.github.rnachoc.migra.core.gate.Gate;
import io.github.rnachoc.migra.core.gate.RuleSet;
import java.time.Clock;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * The parts that Spring cannot create on its own.
 *
 * @author Ignacio Rodriguez Caro
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class CoreConfiguration {

    private static final int PARTITIONS = 3;

    /** The time in UTC. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** The gate with the rules inside this jar. */
    @Bean
    Gate gate() {
        return new Gate(RuleSet.load());
    }

    /** The topic of the events. Spring creates it when Kafka does not have it. */
    @Bean
    NewTopic runsTopic() {
        return TopicBuilder.name(Events.TOPIC).partitions(PARTITIONS).replicas(1).build();
    }
}
