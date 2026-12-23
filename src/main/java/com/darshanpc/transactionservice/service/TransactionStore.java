package com.darshanpc.transactionservice.service;

import com.darshanpc.transactionservice.client.TransferOutcome;
import com.darshanpc.transactionservice.model.OutboxEvent;
import com.darshanpc.transactionservice.model.Transaction;
import com.darshanpc.transactionservice.model.TransactionStatus;
import com.darshanpc.transactionservice.repository.OutboxEventRepository;
import com.darshanpc.transactionservice.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Short database steps of a payment. None of them stay open during a network call. */
@Component
@RequiredArgsConstructor
public class TransactionStore {
    private final TransactionRepository transactionRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public Transaction create(Transaction transaction) {
        return transactionRepository.saveAndFlush(transaction);
    }

    /** Saves the final status and, on success, the event to publish, in one commit. */
    @Transactional
    public Transaction finalise(Transaction transaction, TransferOutcome outcome) {
        TransactionStatus status = outcome.completed() ? TransactionStatus.SUCCESS : TransactionStatus.FAILED;
        int updated = transactionRepository.finalise(
                transaction.getId(), status, outcome.failureReason(), LocalDateTime.now());
        if (updated == 1 && outcome.completed()) {
            outboxRepository.save(new OutboxEvent(transaction.getId(), eventPayload(transaction, outcome)));
        }
        return transactionRepository.findById(transaction.getId()).orElseThrow();
    }

    /** Moves an unresolved transaction to the back of the reconciliation queue. */
    @Transactional
    public void touch(UUID transactionId) {
        transactionRepository.touch(transactionId, LocalDateTime.now());
    }

    private String eventPayload(Transaction transaction, TransferOutcome outcome) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("id", transaction.getId());
        event.put("type", transaction.getType());
        event.put("senderId", transaction.getSenderId());
        event.put("receiverId", transaction.getReceiverId());
        event.put("senderEmail", outcome.fromEmail());
        event.put("receiverEmail", outcome.toEmail());
        event.put("amount", transaction.getAmount());
        event.put("status", TransactionStatus.SUCCESS);
        event.put("idempotencyKey", transaction.getIdempotencyKey());
        return objectMapper.writeValueAsString(event);
    }
}
