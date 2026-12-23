package com.darshanpc.transactionservice.dto;

import com.darshanpc.transactionservice.model.Transaction;
import com.darshanpc.transactionservice.model.TransactionStatus;
import com.darshanpc.transactionservice.model.TransactionType;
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
    private TransactionType type;
    private UUID refundOf;
    private TransactionStatus status;
    private String failureReason;
    private String idempotencyKey;
    private LocalDateTime createdAt;

    public static TransactionResponse from(Transaction transaction) {
        TransactionResponse response = new TransactionResponse();
        response.setId(transaction.getId());
        response.setSenderId(transaction.getSenderId());
        response.setReceiverId(transaction.getReceiverId());
        response.setAmount(transaction.getAmount());
        response.setType(transaction.getType());
        response.setRefundOf(transaction.getRefundOf());
        response.setStatus(transaction.getStatus());
        response.setFailureReason(transaction.getFailureReason());
        response.setIdempotencyKey(transaction.getIdempotencyKey());
        response.setCreatedAt(transaction.getCreatedAt());
        return response;
    }
}
