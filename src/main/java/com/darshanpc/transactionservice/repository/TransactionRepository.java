package com.darshanpc.transactionservice.repository;

import com.darshanpc.transactionservice.model.Transaction;
import com.darshanpc.transactionservice.model.TransactionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TransactionRepository extends JpaRepository<Transaction, UUID> {
    Optional<Transaction> findByIdempotencyKey(String idempotencyKey);

    List<Transaction> findByRefundOfOrderByCreatedAt(UUID refundOf);

    List<Transaction> findTop50ByStatusAndUpdatedAtBeforeOrderByUpdatedAt(
            TransactionStatus status, LocalDateTime updatedBefore);

    /** Only a PENDING transaction can be finalised, so exactly one caller ever wins. */
    @Modifying(clearAutomatically = true)
    @Query("""
            update Transaction t set t.status = :status, t.failureReason = :failureReason, t.updatedAt = :now
            where t.id = :id and t.status = com.darshanpc.transactionservice.model.TransactionStatus.PENDING
            """)
    int finalise(UUID id, TransactionStatus status, String failureReason, LocalDateTime now);

    @Modifying
    @Query("update Transaction t set t.updatedAt = :now where t.id = :id")
    void touch(UUID id, LocalDateTime now);

    @Query("""
            select t from Transaction t
            where ((:sent = true and t.senderId = :accountId) or (:received = true and t.receiverId = :accountId
                       and t.status = com.darshanpc.transactionservice.model.TransactionStatus.SUCCESS))
              and t.status in :statuses
            """)
    Page<Transaction> findHistory(UUID accountId, boolean sent, boolean received,
                                  List<TransactionStatus> statuses, Pageable pageable);

    @Query("""
            select coalesce(sum(case when t.senderId = :accountId then t.amount else 0 end), 0) as totalSent,
                   coalesce(sum(case when t.receiverId = :accountId then t.amount else 0 end), 0) as totalReceived,
                   count(t) as successful
            from Transaction t
            where (t.senderId = :accountId or t.receiverId = :accountId)
              and t.status = com.darshanpc.transactionservice.model.TransactionStatus.SUCCESS
            """)
    Totals findTotals(UUID accountId);

    long countBySenderIdAndStatus(UUID senderId, TransactionStatus status);

    @Query("""
            select cast(t.createdAt as LocalDate) as day, sum(t.amount) as volume
            from Transaction t
            where (t.senderId = :accountId or t.receiverId = :accountId)
              and t.status = com.darshanpc.transactionservice.model.TransactionStatus.SUCCESS
              and t.createdAt >= :since
            group by cast(t.createdAt as LocalDate)
            """)
    List<DailyVolume> findDailyVolume(UUID accountId, LocalDateTime since);

    interface Totals {
        BigDecimal getTotalSent();
        BigDecimal getTotalReceived();
        long getSuccessful();
    }

    interface DailyVolume {
        LocalDate getDay();
        BigDecimal getVolume();
    }
}
