package com.darshanpc.transactionservice;

import com.darshanpc.transactionservice.client.TransferOutcome;
import com.darshanpc.transactionservice.messaging.OutboxPublisher;
import com.darshanpc.transactionservice.model.Transaction;
import com.darshanpc.transactionservice.repository.OutboxEventRepository;
import com.darshanpc.transactionservice.service.TransactionStore;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@EmbeddedKafka(partitions = 1, topics = OutboxPublisher.TOPIC)
@ActiveProfiles("test")
class OutboxPublisherTests {

    @Autowired TransactionStore store;
    @Autowired OutboxPublisher publisher;
    @Autowired OutboxEventRepository outbox;
    @Autowired EmbeddedKafkaBroker broker;

    @Test
    void storedEventReachesKafkaOnce() {
        Transaction transaction = store.create(Transaction.builder().senderId(UUID.randomUUID())
                .receiverId(UUID.randomUUID()).amount(new BigDecimal("12.5"))
                .idempotencyKey(UUID.randomUUID().toString()).build());
        store.finalise(transaction, new TransferOutcome("COMPLETED", null, "a@x.com", "b@x.com"));

        publisher.publishPending();
        publisher.publishPending();

        try (Consumer<String, String> consumer = new DefaultKafkaConsumerFactory<>(
                KafkaTestUtils.consumerProps(broker, "test", true),
                new StringDeserializer(), new StringDeserializer()).createConsumer()) {
            broker.consumeFromAnEmbeddedTopic(consumer, OutboxPublisher.TOPIC);
            Iterable<ConsumerRecord<String, String>> records =
                    KafkaTestUtils.getRecords(consumer, Duration.ofSeconds(10)).records(OutboxPublisher.TOPIC);
            assertThat(records).filteredOn(r -> r.key().equals(transaction.getId().toString())).hasSize(1)
                    .first().satisfies(r -> assertThat(r.value())
                            .contains("\"senderEmail\":\"a@x.com\"", "\"type\":\"PAYMENT\"", "\"status\":\"SUCCESS\""));
        }
        assertThat(outbox.countByPublishedAtIsNull()).isZero();
    }
}
