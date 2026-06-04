package com.darshanpc.transactionservice.service;

import com.darshanpc.transactionservice.dto.TransactionRequest;
import com.darshanpc.transactionservice.dto.TransactionResponse;
import com.darshanpc.transactionservice.model.Transaction;
import com.darshanpc.transactionservice.model.TransactionStatus;
import com.darshanpc.transactionservice.repository.TransactionRepository;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class TransactionService {
    private final TransactionRepository transactionRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final RestTemplate restTemplate;
    private final RedisTemplate<String, Object> redisTemplate;
    private final DistributedLockService distributedLockService;

    private static final String ACCOUNT_SERVICE_URL = "http://localhost:8081/api/accounts";
    private static final String TOPIC = "payment-events";
    private static final String IDEMPOTENCY_PREFIX = "idempotency:";
    private static final long IDEMPOTENCY_TTL_HOURS = 24;

    @Transactional(noRollbackFor = RuntimeException.class)
    public TransactionResponse processPayment(TransactionRequest request){

//        Idempotency Check : same key returns existing Transaction
        String redisKey = IDEMPOTENCY_PREFIX + request.getIdempotencyKey();
        Object cached = redisTemplate.opsForValue().get(redisKey);
        if (cached != null){
            log.info("Duplicate request detected in Redis for key: {}", request.getIdempotencyKey());
            Transaction existing = transactionRepository
                    .findByIdempotencyKey(request.getIdempotencyKey())
                    .orElseThrow(() -> new RuntimeException("Transaction not found"));
            return mapToResponse(existing);
        }

        if(transactionRepository.existsByIdempotencyKey(request.getIdempotencyKey())){
            log.info("Duplicate request detected in DB for key: {}", request.getIdempotencyKey());
            Transaction existing = transactionRepository
                    .findByIdempotencyKey(request.getIdempotencyKey())
                    .orElseThrow(() -> new RuntimeException("Transection not found"));
            redisTemplate.opsForValue().set(
                    redisKey,
                    existing.getId().toString(),
                    IDEMPOTENCY_TTL_HOURS,
                    TimeUnit.HOURS
            );
            return mapToResponse(existing);
        }

//        Save Transection as PENDING
        Transaction transaction = Transaction.builder()
                .senderId(request.getSenderId())
                .receiverId(request.getReceiverId())
                .amount(request.getAmount())
                .idempotencyKey(request.getIdempotencyKey())
                .status(TransactionStatus.PENDING)
                .build();
        transactionRepository.save(transaction);

        boolean lockAcquired = distributedLockService.acquireLock(request.getSenderId());
        if(!lockAcquired){
            transaction.setStatus(TransactionStatus.FAILED);
            transactionRepository.save(transaction);
            throw new RuntimeException("Payment already in progress for this account. Please try again");
        }

        try {
//            Debit Sender
            restTemplate.postForObject(
                    ACCOUNT_SERVICE_URL + "/" + request.getSenderId() + "/withdraw?amount=" + request.getAmount(),
                    null,
                    Object.class
            );

//            Credit Receiver
            restTemplate.postForObject(
                    ACCOUNT_SERVICE_URL + "/" + request.getReceiverId() + "/deposit?amount=" + request.getAmount(),
                    null,
                    Object.class
            );

//            Mark SUCCESS
            transaction.setStatus(TransactionStatus.SUCCESS);
            transaction.setUpdatedAt(LocalDateTime.now());
            transactionRepository.save(transaction);
            redisTemplate.opsForValue().set(
                    redisKey,
                    transaction.getId().toString(),
                    IDEMPOTENCY_TTL_HOURS,
                    TimeUnit.HOURS
            );

//          Fetch emails
            AccountResponse sender = restTemplate.getForObject(
                    ACCOUNT_SERVICE_URL + "/" + request.getSenderId(), AccountResponse.class);
            AccountResponse receiver = restTemplate.getForObject(
                    ACCOUNT_SERVICE_URL + "/" + request.getReceiverId(), AccountResponse.class);

//          Publish to Kafka
            java.util.Map<String, Object> event = new java.util.HashMap<>();
            event.put("id", transaction.getId());
            event.put("senderId", transaction.getSenderId());
            event.put("receiverId", transaction.getReceiverId());
            event.put("senderEmail", sender != null ? sender.getEmail() : "unknown@payment.com");
            event.put("receiverEmail", receiver != null ? receiver.getEmail() : "unknown@payment.com");
            event.put("amount", transaction.getAmount());
            event.put("status", transaction.getStatus().toString());
            event.put("idempotencyKey", transaction.getIdempotencyKey());
            kafkaTemplate.send(TOPIC, transaction.getId().toString(), event);
            log.info("Payment successful: {}", transaction.getId());

        } catch (Exception e){
            transaction.setStatus(TransactionStatus.FAILED);
            transaction.setUpdatedAt(LocalDateTime.now());
            transactionRepository.save(transaction);
            log.error("Payment Failed", e);
            throw new RuntimeException("Payment Failed: " + e.getMessage());
        } finally {
            distributedLockService.releaseLock(request.getSenderId());
        }

        return mapToResponse(transaction);
    }

    public TransactionResponse getTransaction(UUID id){
        Transaction transaction = transactionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Transaction not found: " + id));
        return mapToResponse(transaction);
    }

    private TransactionResponse mapToResponse(Transaction transaction) {
        TransactionResponse response = new TransactionResponse();
        response.setId(transaction.getId());
        response.setSenderId(transaction.getSenderId());
        response.setReceiverId(transaction.getReceiverId());
        response.setAmount(transaction.getAmount());
        response.setStatus(transaction.getStatus());
        response.setIdempotencyKey(transaction.getIdempotencyKey());
        response.setCreatedAt(transaction.getCreatedAt());
        return response;
    }

    @Data
    private static class AccountResponse {
        private UUID id;
        private String email;
        private String name;
        private java.math.BigDecimal balance;
    }
}
