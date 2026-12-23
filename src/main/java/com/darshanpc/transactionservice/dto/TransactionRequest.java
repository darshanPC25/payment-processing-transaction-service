package com.darshanpc.transactionservice.dto;

import jakarta.validation.constraints.*;
import lombok.Data;

import java.math.BigDecimal;
import java.util.UUID;

@Data
public class TransactionRequest {

    @NotNull(message = "Sender ID is required")
    private UUID senderId;

    @NotNull(message = "Receiver ID is required")
    private UUID receiverId;

    @NotNull(message = "Amount is required")
    @DecimalMin(value = "0.01", message = "Amount must be at least 0.01")
    @Digits(integer = 12, fraction = 4, message = "Amount supports up to 12 digits and 4 decimal places")
    private BigDecimal amount;

    @NotBlank(message = "Idempotency key is required")
    @Size(max = 200, message = "Idempotency key is too long")
    @Pattern(regexp = "(?!refund:).*", message = "Idempotency keys cannot start with 'refund:'")
    private String idempotencyKey;
}
