package com.darshanpc.transactionservice.service;

import com.darshanpc.transactionservice.model.Transaction;
import com.darshanpc.transactionservice.model.TransactionStatus;
import com.darshanpc.transactionservice.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/** Finishes payments left PENDING by a timeout, an account-service outage or a crash. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReconciliationJob {
    private final TransactionRepository transactionRepository;
    private final TransactionStore transactionStore;
    private final TransactionService transactionService;

    @Value("${app.reconciliation.min-age}")
    private Duration minAge;

    @Scheduled(fixedDelayString = "${app.reconciliation.interval}", initialDelayString = "${app.reconciliation.interval}")
    public void reconcile() {
        for (Transaction transaction : transactionRepository.findTop50ByStatusAndUpdatedAtBeforeOrderByUpdatedAt(
                TransactionStatus.PENDING, LocalDateTime.now().minus(minAge))) {
            try {
                if (transactionService.settle(transaction).isPending()) {
                    transactionStore.touch(transaction.getId());
                }
            } catch (RuntimeException e) {
                log.error("Could not reconcile transaction {}; it will be retried", transaction.getId(), e);
            }
        }
    }
}
