package com.darshanpc.transactionservice.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/** Remembers finished payments by key. Only a shortcut: PostgreSQL's unique key is the source of truth. */
@Slf4j
@Component
@RequiredArgsConstructor
public class IdempotencyCache {
    private static final String PREFIX = "idempotency:";
    private static final Duration TTL = Duration.ofHours(24);

    private final StringRedisTemplate redisTemplate;

    public Optional<UUID> find(String idempotencyKey) {
        try {
            return Optional.ofNullable(redisTemplate.opsForValue().get(PREFIX + idempotencyKey)).map(UUID::fromString);
        } catch (DataAccessException | IllegalArgumentException e) {
            log.warn("Idempotency cache read failed, using the database: {}", e.getMessage());
            return Optional.empty();
        }
    }

    public void remember(String idempotencyKey, UUID transactionId) {
        try {
            redisTemplate.opsForValue().set(PREFIX + idempotencyKey, transactionId.toString(), TTL);
        } catch (DataAccessException e) {
            log.warn("Idempotency cache write failed: {}", e.getMessage());
        }
    }
}
