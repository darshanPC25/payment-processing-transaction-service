package com.darshanpc.transactionservice.dto;

import com.darshanpc.transactionservice.model.TransactionStatus;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Data
public class TransactionResponse {

    private UUID id;
    private UUID senderId;
    private UUID receiverId;
    private BigDecimal amount;
    private TransactionStatus status;
    private String idempotencyKey;
    private LocalDateTime createdAt;
}
