package com.taskforge.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Component
public class SchedulerLease {
    private static final Logger LOG = LoggerFactory.getLogger(SchedulerLease.class);
    private static final String KEY = "taskforge:scheduler:lease";
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>(
            "if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) else return 0 end", Long.class);
    private final StringRedisTemplate redis;

    public SchedulerLease(StringRedisTemplate redis) { this.redis = redis; }

    public void runIfAcquired(Runnable task) {
        String token = UUID.randomUUID().toString();
        boolean locked;
        try {
            locked = Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(KEY, token, Duration.ofSeconds(15)));
        } catch (RuntimeException unavailable) {
            // Redis merely reduces redundant polling; PostgreSQL still guards every state transition.
            LOG.debug("Redis unavailable; using database row locks only");
            task.run();
            return;
        }
        if (!locked) return;
        try { task.run(); }
        finally {
            try { redis.execute(RELEASE, List.of(KEY), token); }
            catch (RuntimeException unavailable) { LOG.debug("Lease release skipped; TTL will expire"); }
        }
    }
}
