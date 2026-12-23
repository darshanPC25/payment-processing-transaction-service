package com.darshanpc.transactionservice.dto;

/** replayed is true when an earlier request had already created this transaction. */
public record PaymentResult(TransactionResponse transaction, boolean replayed) {
}
