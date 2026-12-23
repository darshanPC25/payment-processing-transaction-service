package com.darshanpc.transactionservice.service;

import com.darshanpc.transactionservice.client.AccountClient;
import com.darshanpc.transactionservice.client.AccountServiceUnavailableException;
import com.darshanpc.transactionservice.client.TransferOutcome;
import com.darshanpc.transactionservice.dto.*;
import com.darshanpc.transactionservice.exception.ApiException;
import com.darshanpc.transactionservice.model.Transaction;
import com.darshanpc.transactionservice.model.TransactionStatus;
import com.darshanpc.transactionservice.model.TransactionType;
import com.darshanpc.transactionservice.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Payment lifecycle: save PENDING, ask account-service to move the money, save the outcome.
 * If the outcome is unknown the payment stays PENDING and ReconciliationJob finishes it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TransactionService {
    private final TransactionRepository transactionRepository;
    private final TransactionStore transactionStore;
    private final AccountClient accountClient;
    private final DistributedLockService lockService;
    private final IdempotencyCache idempotencyCache;

    public PaymentResult processPayment(UUID callerAccountId, TransactionRequest request) {
        if (!request.getSenderId().equals(callerAccountId)) {
            throw ApiException.forbidden("NOT_ACCOUNT_OWNER", "You can only send money from your own account");
        }
        if (request.getSenderId().equals(request.getReceiverId())) {
            throw ApiException.badRequest("SAME_ACCOUNT", "Sender and receiver must be different");
        }

        Optional<Transaction> finished = findExisting(request).filter(t -> !t.isPending());
        if (finished.isPresent()) {
            return result(finished.get(), true);
        }

        return withSenderLock(request.getSenderId(), () -> {
            Optional<Transaction> existing = findExisting(request);
            Transaction transaction = existing.orElseGet(() -> createPayment(request));
            return result(settle(transaction), existing.isPresent());
        });
    }

    /** Sends the full amount back. Only the person who received the payment can do this, and only once. */
    public PaymentResult refund(UUID callerAccountId, UUID paymentId) {
        Transaction payment = findVisible(callerAccountId, paymentId);
        if (!payment.getReceiverId().equals(callerAccountId)) {
            throw ApiException.forbidden("NOT_PAYMENT_RECEIVER", "Only the receiver can refund a payment");
        }
        if (payment.getType() != TransactionType.PAYMENT) {
            throw ApiException.conflict("NOT_REFUNDABLE", "A refund cannot be refunded");
        }

        return withSenderLock(callerAccountId, () -> {
            List<Transaction> attempts = transactionRepository.findByRefundOfOrderByCreatedAt(paymentId);
            Optional<Transaction> active = attempts.stream()
                    .filter(t -> t.getStatus() != TransactionStatus.FAILED)
                    .findFirst();
            Transaction refund = active.orElseGet(() -> transactionStore.create(Transaction.builder()
                    .type(TransactionType.REFUND)
                    .refundOf(paymentId)
                    .senderId(payment.getReceiverId())
                    .receiverId(payment.getSenderId())
                    .amount(payment.getAmount())
                    // Unique, so even without the lock two refunds could not both be created.
                    .idempotencyKey("refund:" + paymentId + ":" + attempts.size())
                    .build()));
            return result(settle(refund), active.isPresent());
        });
    }

    /** Drives a PENDING transaction to its outcome. Safe to repeat and to run concurrently. */
    public Transaction settle(Transaction transaction) {
        if (!transaction.isPending()) {
            return transaction;
        }
        TransferOutcome outcome;
        try {
            outcome = accountClient.transfer(transaction);
        } catch (AccountServiceUnavailableException e) {
            log.warn("Transaction {} stays PENDING: {} ({})", transaction.getId(), e.getMessage(),
                    e.getCause() != null ? e.getCause().getClass().getSimpleName() : "no cause");
            return transaction;
        }
        Transaction settled = transactionStore.finalise(transaction, outcome);
        idempotencyCache.remember(settled.getIdempotencyKey(), settled.getId());
        log.info("Transaction {} is {}", settled.getId(), settled.getStatus());
        return settled;
    }

    public TransactionResponse getTransaction(UUID callerAccountId, UUID id) {
        return TransactionResponse.from(findVisible(callerAccountId, id));
    }

    public PageResponse<TransactionResponse> getHistory(UUID accountId, Direction direction,
                                                        TransactionStatus status, int page, int size) {
        List<TransactionStatus> statuses = status != null ? List.of(status) : List.of(TransactionStatus.values());
        PageRequest pageRequest = PageRequest.of(page, size,
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id")));
        return PageResponse.from(transactionRepository.findHistory(accountId,
                direction != Direction.RECEIVED, direction != Direction.SENT, statuses, pageRequest)
                .map(TransactionResponse::from));
    }

    public TransactionSummary getSummary(UUID accountId) {
        LocalDate firstDay = LocalDate.now().minusDays(6);
        TransactionRepository.Totals totals = transactionRepository.findTotals(accountId);
        Map<LocalDate, BigDecimal> volumes = transactionRepository
                .findDailyVolume(accountId, firstDay.atStartOfDay()).stream()
                .collect(Collectors.toMap(TransactionRepository.DailyVolume::getDay,
                        TransactionRepository.DailyVolume::getVolume));
        List<TransactionSummary.Day> days = IntStream.range(0, 7)
                .mapToObj(firstDay::plusDays)
                .map(day -> new TransactionSummary.Day(day, volumes.getOrDefault(day, BigDecimal.ZERO)))
                .toList();
        return new TransactionSummary(totals.getTotalSent(), totals.getTotalReceived(), totals.getSuccessful(),
                transactionRepository.countBySenderIdAndStatus(accountId, TransactionStatus.FAILED), days);
    }

    private Transaction createPayment(TransactionRequest request) {
        try {
            return transactionStore.create(Transaction.builder()
                    .senderId(request.getSenderId())
                    .receiverId(request.getReceiverId())
                    .amount(request.getAmount())
                    .idempotencyKey(request.getIdempotencyKey())
                    .build());
        } catch (DataIntegrityViolationException e) {
            // Another request stored the same key first.
            return findExisting(request).orElseThrow(() -> e);
        }
    }

    /** Finds the payment already made with this key, and rejects the key if it belongs to a different payment. */
    private Optional<Transaction> findExisting(TransactionRequest request) {
        String key = request.getIdempotencyKey();
        Optional<Transaction> existing = idempotencyCache.find(key)
                .flatMap(transactionRepository::findById)
                .or(() -> transactionRepository.findByIdempotencyKey(key));
        existing.ifPresent(t -> {
            boolean samePayment = t.getSenderId().equals(request.getSenderId())
                    && t.getReceiverId().equals(request.getReceiverId())
                    && t.getAmount().compareTo(request.getAmount()) == 0;
            if (!samePayment) {
                throw ApiException.conflict("IDEMPOTENCY_KEY_REUSED",
                        "This idempotency key was already used for a different payment");
            }
        });
        return existing;
    }

    /** Transactions of other people are reported as missing, so ids cannot be probed. */
    private Transaction findVisible(UUID callerAccountId, UUID id) {
        return transactionRepository.findById(id)
                .filter(t -> t.isVisibleTo(callerAccountId))
                .orElseThrow(ApiException::transactionNotFound);
    }

    private PaymentResult withSenderLock(UUID senderId, Supplier<PaymentResult> action) {
        String token = lockService.acquireLock(senderId).orElseThrow(() -> ApiException.conflict(
                "PAYMENT_IN_PROGRESS",
                "Another payment is already in progress for this account. Retry with the same idempotency key"));
        try {
            return action.get();
        } finally {
            lockService.releaseLock(senderId, token);
        }
    }

    private PaymentResult result(Transaction transaction, boolean replayed) {
        if (transaction.getStatus() == TransactionStatus.FAILED) {
            throw ApiException.declined(
                    transaction.getFailureReason() != null ? transaction.getFailureReason() : "PAYMENT_FAILED");
        }
        return new PaymentResult(TransactionResponse.from(transaction), replayed);
    }

    public enum Direction { ALL, SENT, RECEIVED }
}
