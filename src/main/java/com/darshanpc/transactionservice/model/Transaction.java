package com.darshanpc.transactionservice.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Entity
@Table(name = "transactions")
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Transaction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID senderId;

    @Column(nullable = false)
    private UUID receiverId;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private TransactionType type = TransactionType.PAYMENT;

    /** The payment this transaction refunds; null for payments. */
    private UUID refundOf;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private TransactionStatus status = TransactionStatus.PENDING;

    @Column(length = 50)
    private String failureReason;

    @Column(unique = true, nullable = false)
    private String idempotencyKey;

    @Column(nullable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(nullable = false)
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();

    public boolean isPending() {
        return status == TransactionStatus.PENDING;
    }

    /** The receiver only sees money that arrived, never the sender's pending or declined attempts. */
    public boolean isVisibleTo(UUID accountId) {
        return senderId.equals(accountId)
                || (receiverId.equals(accountId) && status == TransactionStatus.SUCCESS);
    }
}
