package com.darshanpc.transactionservice;

import com.darshanpc.transactionservice.client.AccountClient;
import com.darshanpc.transactionservice.client.AccountServiceUnavailableException;
import com.darshanpc.transactionservice.model.Transaction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AccountClientTests {

    private final RestTemplate restTemplate = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.createServer(restTemplate);
    private final AccountClient client = new AccountClient(restTemplate, "http://accounts", "secret-key");
    private final Transaction transaction = Transaction.builder().id(UUID.randomUUID())
            .senderId(UUID.randomUUID()).receiverId(UUID.randomUUID()).amount(BigDecimal.TEN).build();

    @Test
    void sendsServiceKeyAndTransactionIdAsReference() {
        server.expect(requestTo("http://accounts/internal/transfers"))
                .andExpect(header("X-Internal-Api-Key", "secret-key"))
                .andExpect(jsonPath("$.reference").value(transaction.getId().toString()))
                .andExpect(jsonPath("$.fromAccountId").value(transaction.getSenderId().toString()))
                .andRespond(withSuccess("{\"status\":\"COMPLETED\",\"fromEmail\":\"a@x.com\"}", MediaType.APPLICATION_JSON));
        assertThat(client.transfer(transaction).completed()).isTrue();
    }

    /** None of these prove the transfer did not happen, so none may be treated as a failure. */
    @ParameterizedTest
    @ValueSource(ints = {401, 409, 500, 503})
    void errorResponsesMeanUnknownOutcome(int status) {
        server.expect(anything()).andRespond(withStatus(HttpStatus.valueOf(status)));
        assertThatThrownBy(() -> client.transfer(transaction)).isInstanceOf(AccountServiceUnavailableException.class);
    }

    @Test
    void timeoutMeansUnknownOutcome() {
        server.expect(anything()).andRespond(withException(new IOException("timed out")));
        assertThatThrownBy(() -> client.transfer(transaction)).isInstanceOf(AccountServiceUnavailableException.class);
    }

    @Test
    void unrecognisedBodyMeansUnknownOutcome() {
        server.expect(anything()).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.transfer(transaction)).isInstanceOf(AccountServiceUnavailableException.class);
    }
}
