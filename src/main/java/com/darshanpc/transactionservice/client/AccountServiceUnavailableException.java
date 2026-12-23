package com.darshanpc.transactionservice.client;

/** account-service gave no definite answer, so the transfer may or may not have happened. */
public class AccountServiceUnavailableException extends RuntimeException {
    public AccountServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
