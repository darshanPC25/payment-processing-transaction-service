package com.darshanpc.transactionservice;

import com.darshanpc.transactionservice.service.DistributedLockService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Needs a real Redis: set TEST_REDIS_PORT to run it. */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_REDIS_PORT", matches = "\\d+")
class DistributedLockServiceTests {

    @Autowired DistributedLockService locks;

    @Test
    void onlyTheHolderCanReleaseTheLock() {
        UUID sender = UUID.randomUUID();
        String token = locks.acquireLock(sender).orElseThrow();
        assertThat(locks.acquireLock(sender)).isEmpty();

        locks.releaseLock(sender, "someone-elses-token");
        assertThat(locks.acquireLock(sender)).isEmpty();

        locks.releaseLock(sender, token);
        assertThat(locks.acquireLock(sender)).isPresent();
    }
}
