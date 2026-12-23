package com.darshanpc.transactionservice.controller;

import com.darshanpc.transactionservice.dto.*;
import com.darshanpc.transactionservice.model.TransactionStatus;
import com.darshanpc.transactionservice.security.AuthenticatedUser;
import com.darshanpc.transactionservice.service.TransactionService;
import com.darshanpc.transactionservice.service.TransactionService.Direction;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/transactions")
@RequiredArgsConstructor
public class TransactionController {

    private final TransactionService transactionService;

    @PostMapping
    public ResponseEntity<TransactionResponse> processPayment(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody TransactionRequest request
    ) {
        return toResponse(transactionService.processPayment(user.accountId(), request));
    }

    @GetMapping
    public PageResponse<TransactionResponse> getHistory(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(defaultValue = "ALL") Direction direction,
            @RequestParam(required = false) TransactionStatus status,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "Page cannot be negative") int page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "Size must be 1 to 100")
            @Max(value = 100, message = "Size must be 1 to 100") int size
    ) {
        return transactionService.getHistory(user.accountId(), direction, status, page, size);
    }

    @GetMapping("/summary")
    public TransactionSummary getSummary(@AuthenticationPrincipal AuthenticatedUser user) {
        return transactionService.getSummary(user.accountId());
    }

    @GetMapping("/{id}")
    public ResponseEntity<TransactionResponse> getTransaction(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(transactionService.getTransaction(user.accountId(), id));
    }

    @PostMapping("/{id}/refund")
    public ResponseEntity<TransactionResponse> refund(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id
    ) {
        return toResponse(transactionService.refund(user.accountId(), id));
    }

    /** 201 for a new completed transaction, 200 for a repeat of one, 202 while the outcome is still unknown. */
    private ResponseEntity<TransactionResponse> toResponse(PaymentResult result) {
        HttpStatus status = result.transaction().getStatus() == TransactionStatus.PENDING ? HttpStatus.ACCEPTED
                : result.replayed() ? HttpStatus.OK
                : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(result.transaction());
    }
}
