package com.darshanpc.transactionservice.messaging;

import com.darshanpc.transactionservice.model.OutboxEvent;
import com.darshanpc.transactionservice.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

/**
 * Sends stored events to Kafka in order. An event is marked published only after the broker confirms it,
 * so delivery is at least once and consumers must ignore repeats.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxPublisher {
    public static final String TOPIC = "payment-events";
    private static final long SEND_TIMEOUT_SECONDS = 15;

    private final OutboxEventRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    @Transactional
    @Scheduled(fixedDelayString = "${app.outbox.interval}")
    public void publishPending() {
        for (OutboxEvent event : outboxRepository.lockUnpublished()) {
            try {
                kafkaTemplate.send(TOPIC, event.getTransactionId().toString(), event.getPayload())
                        .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                event.setPublishedAt(LocalDateTime.now());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.warn("Kafka is unavailable; {} event(s) are stored and will be retried: {}",
                        outboxRepository.countByPublishedAtIsNull(), e.getMessage());
                return;
            }
        }
    }
}
