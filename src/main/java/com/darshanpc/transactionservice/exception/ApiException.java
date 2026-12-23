package com.darshanpc.transactionservice.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/** A business error with the HTTP status and stable code the client should receive. */
@Getter
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public static ApiException badRequest(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static ApiException forbidden(String code, String message) {
        return new ApiException(HttpStatus.FORBIDDEN, code, message);
    }

    public static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }

    public static ApiException transactionNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "TRANSACTION_NOT_FOUND", "Transaction not found");
    }

    /** The payment was processed and definitively declined. No money moved. */
    public static ApiException declined(String reason) {
        String message = switch (reason) {
            case "INSUFFICIENT_BALANCE" -> "Insufficient balance to complete this payment";
            case "RECEIVER_NOT_FOUND" -> "Receiver account was not found";
            case "SENDER_NOT_FOUND" -> "Sender account was not found";
            default -> "The payment was declined";
        };
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, reason, message);
    }
}
