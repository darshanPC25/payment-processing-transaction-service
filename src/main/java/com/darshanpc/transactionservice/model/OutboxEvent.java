package com.darshanpc.transactionservice.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/** A Kafka message waiting to be sent. publishedAt stays null until the broker has confirmed it. */
@Getter
@Entity
@NoArgsConstructor
@Table(name = "outbox_events")
public class OutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, updatable = false)
    private UUID transactionId;

    @Column(nullable = false, updatable = false, length = 4000)
    private String payload;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Setter
    private LocalDateTime publishedAt;

    public OutboxEvent(UUID transactionId, String payload) {
        this.transactionId = transactionId;
        this.payload = payload;
    }
}
