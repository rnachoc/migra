package io.github.rnachoc.migra.shadow;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;

/**
 * Tests what goes to Kafka, with a producer that stays in memory.
 *
 * @author Ignacio Rodriguez Caro
 */
class KafkaPublisherTest {

    private final MockProducer<String, String> producer =
            new MockProducer<>(false, null, new StringSerializer(), new StringSerializer());
    private final KafkaPublisher publisher = new KafkaPublisher(producer, KafkaPublisher.TOPIC);

    /** The operation is the key, and the value has places and no values. */
    @Test
    void publishesADivergence() {
        publisher.publish(new Divergence("7", "POST /api/products", false, true, 201, 400, List.of("status", "body")));
        producer.completeNext();

        ProducerRecord<String, String> sent = producer.history().getFirst();
        assertEquals("migra.shadow.divergences", sent.topic());
        assertEquals("POST /api/products", sent.key());
        assertEquals("""
                {"id":"7","operation":"POST /api/products","uncertain":false,"afterWrite":true,\
                "expected":201,"actual":400,"places":["status","body"]}""", sent.value());
        assertEquals(0, publisher.failures());
    }

    /** A divergence that Kafka refuses is counted. */
    @Test
    void countsFailures() {
        publisher.publish(new Divergence("7", "GET /a", false, false, 200, 500, List.of("status")));
        producer.errorNext(new KafkaException("no broker"));

        assertEquals(1, publisher.failures());
    }
}
