package com.darshanpc.transactionservice.client;

import com.darshanpc.transactionservice.model.Transaction;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.util.UUID;

@Component
public class AccountClient {
    private static final String API_KEY_HEADER = "X-Internal-Api-Key";

    private final RestTemplate restTemplate;
    private final String transferUrl;
    private final String apiKey;

    public AccountClient(RestTemplate restTemplate,
                         @Value("${account-service.url}") String baseUrl,
                         @Value("${internal.api-key}") String apiKey) {
        this.restTemplate = restTemplate;
        this.transferUrl = baseUrl + "/internal/transfers";
        this.apiKey = apiKey;
    }

    /**
     * Debits the sender and credits the receiver in one step. The transaction id is the reference,
     * so calling this again for the same transaction is always safe.
     */
    public TransferOutcome transfer(Transaction transaction) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(API_KEY_HEADER, apiKey);
        TransferCommand command = new TransferCommand(transaction.getId(),
                transaction.getSenderId(), transaction.getReceiverId(), transaction.getAmount());
        TransferOutcome outcome;
        try {
            outcome = restTemplate.postForObject(transferUrl, new HttpEntity<>(command, headers), TransferOutcome.class);
        } catch (RestClientException e) {
            throw new AccountServiceUnavailableException("No definite answer from account-service", e);
        }
        if (outcome == null || !(outcome.completed() || outcome.rejected())) {
            throw new AccountServiceUnavailableException("Unrecognised answer from account-service", null);
        }
        return outcome;
    }

    private record TransferCommand(UUID reference, UUID fromAccountId, UUID toAccountId, BigDecimal amount) {
    }
}
