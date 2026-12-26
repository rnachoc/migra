package io.github.rnachoc.migra.shadow;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.serialization.StringSerializer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publishes divergences to a topic of Kafka. The key is the operation, so those of one operation stay in order.
 *
 * @author Ignacio Rodriguez Caro
 */
final class KafkaPublisher implements DivergencePublisher {

    static final String TOPIC = "migra.shadow.divergences";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Producer<String, String> producer;
    private final String topic;
    private final AtomicLong failures = new AtomicLong();

    /** Uses a producer, which it closes in the end. */
    KafkaPublisher(Producer<String, String> producer, String topic) {
        this.producer = producer;
        this.topic = topic;
    }

    /** Connects to some servers of Kafka. The topic has to be there. */
    static KafkaPublisher connect(String servers, String topic) {
        return new KafkaPublisher(new KafkaProducer<>(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, servers,
                ProducerConfig.ACKS_CONFIG, "all", ProducerConfig.MAX_BLOCK_MS_CONFIG, 5000,
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 10_000, ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 30_000),
                new StringSerializer(), new StringSerializer()), topic);
    }

    @Override
    public void publish(Divergence divergence) {
        try {
            producer.send(new ProducerRecord<>(topic, divergence.operation(), JSON.writeValueAsString(divergence)),
                    (_, error) -> {
                        if (error != null) {
                            failures.incrementAndGet();
                        }
                    });
        } catch (KafkaException _) {
            failures.incrementAndGet();
        }
    }

    @Override
    public long failures() {
        return failures.get();
    }

    @Override
    public void close() {
        producer.close(Duration.ofSeconds(10));
    }
}
