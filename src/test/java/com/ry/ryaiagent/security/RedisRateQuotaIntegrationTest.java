package com.ry.ryaiagent.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

@EnabledIfEnvironmentVariable(named = "RUN_REDIS_TEST", matches = "true")
class RedisRateQuotaIntegrationTest {
    @Test
    void twoCallersShareAtomicQuotaAndKeepUsersSeparate() {
        var connection = new LettuceConnectionFactory(new RedisStandaloneConfiguration("127.0.0.1", 6379));
        connection.afterPropertiesSet();
        try {
            String prefix = "test:" + UUID.randomUUID() + ":";
            var a = new RedisRateQuota(new StringRedisTemplate(connection), prefix);
            var b = new RedisRateQuota(new StringRedisTemplate(connection), prefix);
            long admitted = IntStream.range(0, 16).parallel()
                    .filter(i -> (i % 2 == 0 ? a : b).retryAfterMillis("same", 4, 60_000) == 0)
                    .count();
            assertEquals(4, admitted);
            assertEquals(0, b.retryAfterMillis("another", 4, 60_000));
        } finally {
            connection.destroy();
        }
    }
}
