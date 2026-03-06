package com.example.counterapproach.service;

import com.example.counterapproach.config.AppProperties;
import com.example.counterapproach.repository.UrlMappingRepository;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Periodically flushes per-URL click counts stored in Redis to the database.
 *
 * Why this exists:
 *   Each redirect does a Redis INCR on "url-shortener:clicks:{shortCode}" instead
 *   of a DB write. This keeps redirects fast. This service is the reconciliation
 *   step that makes the click counts in the DB eventually consistent.
 *
 * Atomicity:
 *   getAndSet(key, "0") is atomic — we read and reset in one command.
 *   Any new INCRs that arrive between our getAndSet and the DB write just
 *   accumulate on top of "0" and will be picked up in the next cycle.
 *
 * Production note:
 *   For large deployments, replace redisTemplate.keys() with SCAN to avoid
 *   blocking Redis. This is intentionally kept simple for the project scope.
 */
@Service
public class ClickCountSyncService {

    private static final Logger log = LoggerFactory.getLogger(ClickCountSyncService.class);
    private static final String CLICK_KEY_PREFIX = "url-shortener:clicks:";
    private static final String CLICK_KEY_PATTERN = CLICK_KEY_PREFIX + "*";

    private final StringRedisTemplate redisTemplate;
    private final UrlMappingRepository repository;
    private final AppProperties appProperties;

    public ClickCountSyncService(
            StringRedisTemplate redisTemplate,
            UrlMappingRepository repository,
            AppProperties appProperties
    ) {
        this.redisTemplate = redisTemplate;
        this.repository = repository;
        this.appProperties = appProperties;
    }

    @Scheduled(fixedDelayString = "#{appProperties.redis.clickSyncIntervalMs}")
    @Transactional
    public void syncClickCounts() {
        Set<String> keys;
        try {
            keys = redisTemplate.keys(CLICK_KEY_PATTERN);
        } catch (RedisConnectionFailureException e) {
            log.warn("Redis unavailable during click count sync — will retry next cycle");
            return;
        }

        if (keys == null || keys.isEmpty()) {
            return;
        }

        log.debug("Syncing click counts for {} short code(s)", keys.size());

        for (String key : keys) {
            try {
                // Atomically swap the current count for 0.
                // Any INCRs that arrive after this line accumulate on 0
                // and are picked up in the next cycle.
                String rawCount = redisTemplate.opsForValue().getAndSet(key, "0");
                if (rawCount == null || "0".equals(rawCount)) {
                    continue;
                }

                long delta = Long.parseLong(rawCount);
                String shortCode = key.substring(CLICK_KEY_PREFIX.length());

                repository.findByShortCode(shortCode).ifPresent(mapping -> {
                    mapping.setClickCount(mapping.getClickCount() + delta);
                    repository.save(mapping);
                    log.debug("Flushed {} click(s) for short code '{}'", delta, shortCode);
                });

            } catch (NumberFormatException e) {
                log.warn("Unexpected value in click count key {}: {}", key, e.getMessage());
            } catch (RedisConnectionFailureException e) {
                log.warn("Redis connection lost mid-sync for key {}", key);
            } catch (Exception e) {
                log.error("Unexpected error syncing click count for key {}: {}", key, e.getMessage());
            }
        }
    }
}
