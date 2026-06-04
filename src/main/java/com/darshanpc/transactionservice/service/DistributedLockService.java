package com.darshanpc.transactionservice.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.PartialUpdate;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.security.PublicKey;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class DistributedLockService {
    private final RedisTemplate<String, Object> redisTemplate;

    private static final String LOCK_PREFIX = "lock:payment:";
    private static final long LOCK_TTL_SECONDS = 30;

    public boolean acquireLock(UUID senderId){
        String lockKey = LOCK_PREFIX + senderId;
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                lockKey,
                "LOCKED",
                LOCK_TTL_SECONDS,
                TimeUnit.SECONDS
        );
        log.info("Lock acquire attempt for sender {}: {}", senderId, acquired);
        return Boolean.TRUE.equals(acquired);
    }

    public void releaseLock(UUID senderId){
        String lockKey = LOCK_PREFIX + senderId;
        redisTemplate.delete(lockKey);
        log.info("Lock released for sender {}", senderId);
    }
}
