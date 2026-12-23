package com.darshanpc.transactionservice;

import com.darshanpc.transactionservice.client.AccountClient;
import com.darshanpc.transactionservice.client.AccountServiceUnavailableException;
import com.darshanpc.transactionservice.client.TransferOutcome;
import com.darshanpc.transactionservice.model.Transaction;
import com.darshanpc.transactionservice.model.TransactionStatus;
import com.darshanpc.transactionservice.repository.OutboxEventRepository;
import com.darshanpc.transactionservice.repository.TransactionRepository;
import com.darshanpc.transactionservice.service.DistributedLockService;
import com.darshanpc.transactionservice.service.IdempotencyCache;
import com.darshanpc.transactionservice.service.ReconciliationJob;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TransactionApiTests {

    private static final TransferOutcome COMPLETED = new TransferOutcome("COMPLETED", null, "a@x.com", "b@x.com");
    private static final TransferOutcome NO_FUNDS = new TransferOutcome("REJECTED", "INSUFFICIENT_BALANCE", "a@x.com", "b@x.com");

    @Autowired MockMvc mvc;
    @Autowired TransactionRepository transactions;
    @Autowired OutboxEventRepository outbox;
    @Autowired ReconciliationJob reconciliation;
    @MockitoBean AccountClient accountClient;
    @MockitoBean DistributedLockService locks;
    @MockitoBean IdempotencyCache cache;

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final String key = UUID.randomUUID().toString();

    @BeforeEach
    void setUp() {
        when(locks.acquireLock(any())).thenReturn(Optional.of("token"));
        when(accountClient.transfer(any())).thenReturn(COMPLETED);
    }

    private ResultActions as(UUID account, MockHttpServletRequestBuilder request) throws Exception {
        String token = Jwts.builder().setSubject("user@example.com").claim("accountId", account.toString())
                .setExpiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor("test-only-jwt-secret-with-more-than-32-bytes".getBytes())).compact();
        return mvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private ResultActions pay(UUID caller, UUID from, UUID to, String amount, String idempotencyKey) throws Exception {
        return as(caller, post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                {"senderId":"%s","receiverId":"%s","amount":%s,"idempotencyKey":"%s"}
                """.formatted(from, to, amount, idempotencyKey)));
    }

    private Transaction saved() {
        return transactions.findByIdempotencyKey(key).orElseThrow();
    }

    private long eventsFor(UUID transactionId) {
        return outbox.findAll().stream().filter(e -> e.getTransactionId().equals(transactionId)).count();
    }

    @Test
    void successfulPaymentIsRecordedWithOneEvent() throws Exception {
        pay(alice, alice, bob, "25.50", key).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCESS")).andExpect(jsonPath("$.type").value("PAYMENT"));
        assertThat(eventsFor(saved().getId())).isEqualTo(1);
        verify(locks).releaseLock(alice, "token");
    }

    @Test
    void sameKeyReturnsFirstResultWithoutChargingAgain() throws Exception {
        pay(alice, alice, bob, "10", key).andExpect(status().isCreated());
        pay(alice, alice, bob, "10.00", key).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(saved().getId().toString()));
        verify(accountClient, times(1)).transfer(any());
    }

    @Test
    void sameKeyForDifferentPaymentIsRejected() throws Exception {
        pay(alice, alice, bob, "10", key).andExpect(status().isCreated());
        pay(alice, alice, bob, "11", key).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        pay(bob, bob, alice, "10", key).andExpect(status().isConflict());
        verify(accountClient, times(1)).transfer(any());
    }

    @Test
    void insufficientBalanceIsAFinalFailure() throws Exception {
        when(accountClient.transfer(any())).thenReturn(NO_FUNDS);
        for (int i = 0; i < 2; i++) {
            pay(alice, alice, bob, "10", key).andExpect(status().is(422))
                    .andExpect(jsonPath("$.code").value("INSUFFICIENT_BALANCE"));
        }
        assertThat(saved().getStatus()).isEqualTo(TransactionStatus.FAILED);
        assertThat(eventsFor(saved().getId())).isZero();
        verify(accountClient, times(1)).transfer(any());
    }

    @Test
    void unknownOutcomeStaysPendingAndRetryWithSameKeyFinishesIt() throws Exception {
        when(accountClient.transfer(any()))
                .thenThrow(new AccountServiceUnavailableException("timeout", null)).thenReturn(COMPLETED);
        pay(alice, alice, bob, "10", key).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"));
        pay(alice, alice, bob, "10", key).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
        assertThat(eventsFor(saved().getId())).isEqualTo(1);
    }

    @Test
    void reconciliationFinishesPendingPayments() throws Exception {
        when(accountClient.transfer(any()))
                .thenThrow(new AccountServiceUnavailableException("down", null)).thenReturn(COMPLETED);
        pay(alice, alice, bob, "10", key).andExpect(status().isAccepted());
        Thread.sleep(20);
        reconciliation.reconcile();
        assertThat(saved().getStatus()).isEqualTo(TransactionStatus.SUCCESS);
        reconciliation.reconcile();
        assertThat(eventsFor(saved().getId())).isEqualTo(1);
    }

    @Test
    void lockedSenderGetsConflictAndNothingIsSaved() throws Exception {
        when(locks.acquireLock(alice)).thenReturn(Optional.empty());
        pay(alice, alice, bob, "10", key).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_IN_PROGRESS"));
        assertThat(transactions.findByIdempotencyKey(key)).isEmpty();
    }

    @Test
    void duplicatesRacingPastTheLockStillCreateOneTransaction() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(10);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return pay(alice, alice, bob, "10", key).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> future : futures) {
                assertThat(future.get(30, TimeUnit.SECONDS)).isIn(200, 201);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(eventsFor(saved().getId())).isEqualTo(1);
    }

    @Test
    void cannotPayFromSomeoneElsesAccountOrToYourself() throws Exception {
        pay(alice, bob, alice, "10", key).andExpect(status().isForbidden());
        pay(alice, alice, alice, "10", key).andExpect(status().isBadRequest());
        verifyNoInteractions(accountClient);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-5", "0.001", "1.00001", "null"})
    void invalidAmountsAreRejected(String amount) throws Exception {
        pay(alice, alice, bob, amount, key).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.amount").exists());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "refund:abc"})
    void invalidKeysAreRejected(String badKey) throws Exception {
        pay(alice, alice, bob, "1", badKey).andExpect(status().isBadRequest());
    }

    @Test
    void authenticationIsRequired() throws Exception {
        mvc.perform(get("/api/transactions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/transactions").header("Authorization", "Bearer junk")).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyParticipantsCanSeeATransaction() throws Exception {
        pay(alice, alice, bob, "10", key);
        String url = "/api/transactions/" + saved().getId();
        as(alice, get(url)).andExpect(status().isOk());
        as(bob, get(url)).andExpect(status().isOk());
        as(UUID.randomUUID(), get(url)).andExpect(status().isNotFound());
        as(alice, get("/api/transactions/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void historyIsPagedAndFiltered() throws Exception {
        for (int i = 0; i < 3; i++) pay(alice, alice, bob, "10", UUID.randomUUID().toString());
        pay(bob, bob, alice, "4", UUID.randomUUID().toString());
        when(accountClient.transfer(any())).thenReturn(NO_FUNDS);
        pay(alice, alice, bob, "99", UUID.randomUUID().toString());

        as(alice, get("/api/transactions?size=2")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(5)).andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.content[0].status").value("FAILED"));
        as(alice, get("/api/transactions?direction=RECEIVED")).andExpect(jsonPath("$.totalElements").value(1));
        as(alice, get("/api/transactions?direction=SENT&status=SUCCESS")).andExpect(jsonPath("$.totalElements").value(3));
        as(alice, get("/api/transactions?size=101")).andExpect(status().isBadRequest());
        as(alice, get("/api/transactions?status=NOPE")).andExpect(status().isBadRequest());

        as(alice, get("/api/transactions/summary")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSent").value(30.0)).andExpect(jsonPath("$.totalReceived").value(4.0))
                .andExpect(jsonPath("$.successful").value(4)).andExpect(jsonPath("$.failed").value(1))
                .andExpect(jsonPath("$.lastSevenDays.length()").value(7))
                .andExpect(jsonPath("$.lastSevenDays[6].volume").value(34.0));
        as(UUID.randomUUID(), get("/api/transactions/summary")).andExpect(jsonPath("$.totalSent").value(0));
    }

    @Test
    void receiverCanRefundOnce() throws Exception {
        pay(alice, alice, bob, "10", key);
        String url = "/api/transactions/" + saved().getId() + "/refund";
        as(alice, post(url)).andExpect(status().isForbidden());
        as(UUID.randomUUID(), post(url)).andExpect(status().isNotFound());
        as(bob, post(url)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("REFUND"))
                .andExpect(jsonPath("$.senderId").value(bob.toString()))
                .andExpect(jsonPath("$.refundOf").value(saved().getId().toString()));
        as(bob, post(url)).andExpect(status().isOk());
        verify(accountClient, times(2)).transfer(any());

        UUID refundId = transactions.findByRefundOfOrderByCreatedAt(saved().getId()).get(0).getId();
        as(alice, post("/api/transactions/" + refundId + "/refund")).andExpect(status().isConflict());
    }

    @Test
    void declinedRefundCanBeTriedAgain() throws Exception {
        pay(alice, alice, bob, "10", key);
        String url = "/api/transactions/" + saved().getId() + "/refund";
        when(accountClient.transfer(any())).thenReturn(NO_FUNDS);
        as(bob, post(url)).andExpect(status().is(422));
        when(accountClient.transfer(any())).thenReturn(COMPLETED);
        as(bob, post(url)).andExpect(status().isCreated());
    }

    @Test
    void failedPaymentCannotBeRefunded() throws Exception {
        when(accountClient.transfer(any())).thenReturn(NO_FUNDS);
        pay(alice, alice, bob, "10", key);
        as(bob, post("/api/transactions/" + saved().getId() + "/refund")).andExpect(status().isNotFound());
    }

    @Test
    void receiverDoesNotSeeDeclinedPayments() throws Exception {
        when(accountClient.transfer(any())).thenReturn(NO_FUNDS);
        pay(alice, alice, bob, "10", key);
        as(bob, get("/api/transactions")).andExpect(jsonPath("$.totalElements").value(0));
        as(bob, get("/api/transactions/" + saved().getId())).andExpect(status().isNotFound());
        as(alice, get("/api/transactions/" + saved().getId())).andExpect(status().isOk());
    }
}
