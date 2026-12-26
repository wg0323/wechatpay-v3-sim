package com.wechatpaysim.protocol.security;

import com.wechatpaysim.config.SimProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 进程内请求 nonce 去重缓存，仅在时间窗内生效，不落库。
 */
@Component
@RequiredArgsConstructor
public class NonceCache {

    private final SimProperties properties;
    private final ConcurrentHashMap<String, Long> cache = new ConcurrentHashMap<>();

    public boolean tryUse(String key) {
        long now = System.currentTimeMillis();
        long windowMs = Math.max(1, properties.getAuth().getNonceCacheSeconds()) * 1000L;
        AtomicBoolean replayed = new AtomicBoolean(false);
        cache.compute(key, (k, expireAt) -> {
            if (expireAt != null && expireAt > now) {
                replayed.set(true);
                return expireAt;
            }
            return now + windowMs;
        });
        if (cache.size() > 10000) {
            cache.entrySet().removeIf(entry -> entry.getValue() <= now);
        }
        return !replayed.get();
    }
}
