package com.darshanpc.transactionservice.controller;

import com.darshanpc.transactionservice.dto.TransactionRequest;
import com.darshanpc.transactionservice.dto.TransactionResponse;
import com.darshanpc.transactionservice.service.TransactionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/transactions")
@RequiredArgsConstructor
public class TransactionController {

    private final TransactionService transactionService;

    @PostMapping
    public ResponseEntity<TransactionResponse> processPayment(
            @RequestBody TransactionRequest request
            ){
        TransactionResponse response = transactionService.processPayment(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);

    }

    @GetMapping("/{id}")
    public ResponseEntity<TransactionResponse> getTransaction(
            @RequestBody UUID id
            ){
        TransactionResponse response = transactionService.getTransaction(id);
        return ResponseEntity.ok(response);
    }

}
