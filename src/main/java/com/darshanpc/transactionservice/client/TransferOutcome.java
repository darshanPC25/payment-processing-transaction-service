package com.darshanpc.transactionservice.client;

/** account-service's definite answer: COMPLETED, or REJECTED with a reason. */
public record TransferOutcome(String status, String failureReason, String fromEmail, String toEmail) {

    public boolean completed() {
        return "COMPLETED".equals(status);
    }

    public boolean rejected() {
        return "REJECTED".equals(status);
    }
}
