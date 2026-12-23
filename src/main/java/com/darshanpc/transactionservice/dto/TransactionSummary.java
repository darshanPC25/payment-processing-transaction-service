package com.darshanpc.transactionservice.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Totals count successful transactions only. failed counts the caller's own declined payments. */
public record TransactionSummary(
        BigDecimal totalSent,
        BigDecimal totalReceived,
        long successful,
        long failed,
        List<Day> lastSevenDays
) {
    public record Day(LocalDate date, BigDecimal volume) {
    }
}
