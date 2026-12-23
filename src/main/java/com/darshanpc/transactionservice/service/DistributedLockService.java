package com.darshanpc.transactionservice.service;

import com.darshanpc.transactionservice.exception.ApiException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * One payment at a time per sender. This is a fast guard in front of the real protection,
 * which is the row locking and unique references in account-service.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DistributedLockService {
    private static final String LOCK_PREFIX = "lock:payment:";
    private static final Duration LOCK_TTL = Duration.ofSeconds(30);

    /** Deletes the lock only if it still holds our token, so we never release someone else's lock. */
    private static final RedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('get', KEYS[1]) == ARGV[1] then
                return redis.call('del', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    /** Returns the token needed to release the lock, or empty if another payment holds it. */
    public Optional<String> acquireLock(UUID senderId) {
        String token = UUID.randomUUID().toString();
        try {
            Boolean acquired = redisTemplate.opsForValue().setIfAbsent(LOCK_PREFIX + senderId, token, LOCK_TTL);
            return Boolean.TRUE.equals(acquired) ? Optional.of(token) : Optional.empty();
        } catch (DataAccessException e) {
            log.error("Redis is unavailable, refusing the payment: {}", e.getMessage());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENTS_UNAVAILABLE",
                    "Payments are temporarily unavailable. Nothing was charged; please retry shortly");
        }
    }

    public void releaseLock(UUID senderId, String token) {
        try {
            redisTemplate.execute(RELEASE_SCRIPT, List.of(LOCK_PREFIX + senderId), token);
        } catch (DataAccessException e) {
            log.warn("Could not release payment lock for {}; it will expire by itself", senderId);
        }
    }
}
