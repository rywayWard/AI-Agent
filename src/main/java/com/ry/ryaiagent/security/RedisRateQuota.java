package com.ry.ryaiagent.security;

import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

final class RedisRateQuota {
    private static final RedisScript<Long> CONSUME = RedisScript.of("""
            local count = tonumber(redis.call('GET', KEYS[1]) or '0')
            if count == 0 then
                redis.call('SET', KEYS[1], 1, 'PX', ARGV[2])
                return 0
            end
            local ttl = redis.call('PTTL', KEYS[1])
            if ttl < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[2])
                ttl = tonumber(ARGV[2])
            end
            if count >= tonumber(ARGV[1]) then return math.max(1, ttl) end
            redis.call('INCR', KEYS[1])
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final String prefix;

    RedisRateQuota(StringRedisTemplate redis, String prefix) {
        this.redis = redis;
        this.prefix = prefix;
    }

    long retryAfterMillis(String userId, int limit, long windowMillis) {
        Long result = redis.execute(CONSUME, List.of(prefix + userId),
                Integer.toString(limit), Long.toString(windowMillis));
        if (result == null) throw new DataRetrievalFailureException("Missing Redis rate limit response");
        return result;
    }
}
