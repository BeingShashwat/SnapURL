package com.example.counterapproach.service;

import com.example.counterapproach.config.AppProperties;
import com.example.counterapproach.dto.CachedUrlPayload;
import com.example.counterapproach.dto.ShortenUrlRequest;
import com.example.counterapproach.dto.ShortenUrlResponse;
import com.example.counterapproach.dto.UrlStatsResponse;
import com.example.counterapproach.entity.UrlMapping;
import com.example.counterapproach.exception.InvalidRequestException;
import com.example.counterapproach.exception.ShortCodeConflictException;
import com.example.counterapproach.exception.ShortCodeExpiredException;
import com.example.counterapproach.exception.ShortCodeNotFoundException;
import com.example.counterapproach.repository.UrlMappingRepository;
import com.example.counterapproach.util.Base62Encoder;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UrlShortenerService {

    private static final Logger log = LoggerFactory.getLogger(UrlShortenerService.class);
    private static final int GENERATED_CODE_LENGTH = 6;
    private static final int MAX_GENERATION_RETRIES = 5;

    private final UrlMappingRepository repository;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final AppProperties appProperties;
    private final AtomicLong localFallbackCounter = new AtomicLong(100000);

    public UrlShortenerService(
            UrlMappingRepository repository,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            AppProperties appProperties
    ) {
        this.repository = repository;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.appProperties = appProperties;
    }

    @Transactional
    public ShortenUrlResponse createShortUrl(ShortenUrlRequest request) {
        String normalizedLongUrl = normalizeLongUrl(request.getLongUrl());
        LocalDateTime expirationDate = validateExpiration(request.getExpirationDate());
        String requestedCustomCode = normalizeCustomCode(request.getCustomCode());

        UrlMapping savedMapping = requestedCustomCode != null
                ? createCustomMapping(normalizedLongUrl, requestedCustomCode, expirationDate)
                : createGeneratedMapping(normalizedLongUrl, expirationDate);

        cacheMapping(savedMapping);
        return toResponse(savedMapping);
    }

    @Transactional
    public String resolveLongUrl(String shortCode) {
        String normalizedCode = normalizeShortCodeForLookup(shortCode);

        Optional<CachedUrlPayload> cachedPayload = getCachedPayload(normalizedCode);
        if (cachedPayload.isPresent()) {
            CachedUrlPayload payload = cachedPayload.get();
            if (isExpired(payload.expiresAt())) {
                evictCache(normalizedCode);
                throw new ShortCodeExpiredException("This short URL has expired");
            }
            // FIX: was a DB read + write on every cache hit — now just a Redis INCR.
            // ClickCountSyncService flushes these counts to the DB in the background.
            incrementClickCount(normalizedCode);
            return payload.longUrl();
        }

        UrlMapping mapping = repository.findByShortCode(normalizedCode)
                .orElseThrow(() -> new ShortCodeNotFoundException("Short URL not found"));

        if (isExpired(mapping.getExpiresAt())) {
            throw new ShortCodeExpiredException("This short URL has expired");
        }

        // On a cache miss we still update lastAccessedAt in the DB,
        // but click count itself is handled by Redis INCR below.
        mapping.setLastAccessedAt(LocalDateTime.now());
        repository.save(mapping);
        incrementClickCount(normalizedCode);
        cacheMapping(mapping);
        return mapping.getLongUrl();
    }

    public UrlStatsResponse getStats(String shortCode) {
        String normalizedCode = normalizeShortCodeForLookup(shortCode);

        UrlMapping mapping = repository.findByShortCode(normalizedCode)
                .orElseThrow(() -> new ShortCodeNotFoundException("Short URL not found"));

        // DB holds the last-synced count. Redis may have a pending delta
        // from clicks that haven't been flushed to the DB yet.
        long pendingClicks = 0;
        try {
            String raw = redisTemplate.opsForValue().get(clickCountKey(normalizedCode));
            if (raw != null && !raw.isBlank()) {
                pendingClicks = Long.parseLong(raw);
            }
        } catch (RedisConnectionFailureException e) {
            log.warn("Redis unavailable while reading click count stats for {}", normalizedCode);
        }

        return toStatsResponse(mapping, pendingClicks);
    }

    @Transactional
    public void deleteShortUrl(String shortCode) {
        String normalizedCode = normalizeShortCodeForLookup(shortCode);

        UrlMapping mapping = repository.findByShortCode(normalizedCode)
                .orElseThrow(() -> new ShortCodeNotFoundException("Short URL not found"));

        repository.delete(mapping);
        evictCache(normalizedCode);

        try {
            redisTemplate.delete(clickCountKey(normalizedCode));
        } catch (RedisConnectionFailureException e) {
            log.warn("Redis unavailable while deleting click count key for {}", normalizedCode);
        }
    }

    // ── private helpers ────────────────────────────────────────────────────────

    private UrlMapping createCustomMapping(String longUrl, String customCode, LocalDateTime expirationDate) {
        if (repository.existsByShortCode(customCode)) {
            throw new ShortCodeConflictException("Custom short code already exists");
        }

        UrlMapping mapping = buildMapping(longUrl, customCode, true, expirationDate);
        try {
            return repository.saveAndFlush(mapping);
        } catch (DataIntegrityViolationException exception) {
            throw new ShortCodeConflictException("Custom short code already exists");
        }
    }

    private UrlMapping createGeneratedMapping(String longUrl, LocalDateTime expirationDate) {
        for (int attempt = 0; attempt < MAX_GENERATION_RETRIES; attempt++) {
            String generatedCode = Base62Encoder.encode(nextCounterValue(), GENERATED_CODE_LENGTH);
            UrlMapping mapping = buildMapping(longUrl, generatedCode, false, expirationDate);

            try {
                return repository.saveAndFlush(mapping);
            } catch (DataIntegrityViolationException exception) {
                log.warn("Generated short code collision detected for code {}", generatedCode);
            }
        }

        throw new ShortCodeConflictException("Could not allocate a unique short code after retries");
    }

    private UrlMapping buildMapping(String longUrl, String shortCode, boolean customCode, LocalDateTime expirationDate) {
        UrlMapping mapping = new UrlMapping();
        mapping.setLongUrl(longUrl);
        mapping.setShortCode(shortCode);
        mapping.setCustomCode(customCode);
        mapping.setExpiresAt(expirationDate);
        mapping.setClickCount(0);
        mapping.setCreatedAt(LocalDateTime.now());
        return mapping;
    }

    private ShortenUrlResponse toResponse(UrlMapping mapping) {
        ShortenUrlResponse response = new ShortenUrlResponse();
        response.setLongUrl(mapping.getLongUrl());
        response.setShortCode(mapping.getShortCode());
        response.setShortUrl(buildShortUrl(mapping.getShortCode()));
        response.setCustomCode(mapping.isCustomCode());
        response.setExpirationDate(mapping.getExpiresAt());
        return response;
    }

    private UrlStatsResponse toStatsResponse(UrlMapping mapping, long pendingClickDelta) {
        UrlStatsResponse response = new UrlStatsResponse();
        response.setShortCode(mapping.getShortCode());
        response.setShortUrl(buildShortUrl(mapping.getShortCode()));
        response.setLongUrl(mapping.getLongUrl());
        response.setCustomCode(mapping.isCustomCode());
        response.setClickCount(mapping.getClickCount() + pendingClickDelta);
        response.setCreatedAt(mapping.getCreatedAt());
        response.setExpiresAt(mapping.getExpiresAt());
        response.setLastAccessedAt(mapping.getLastAccessedAt());
        response.setExpired(isExpired(mapping.getExpiresAt()));
        return response;
    }

    private String buildShortUrl(String shortCode) {
        String baseUrl = appProperties.getBaseUrl();
        return baseUrl.endsWith("/") ? baseUrl + shortCode : baseUrl + "/" + shortCode;
    }

    private String normalizeLongUrl(String longUrl) {
        if (longUrl == null || longUrl.isBlank()) {
            throw new InvalidRequestException("longUrl is required");
        }

        String normalized = longUrl.trim();
        try {
            URI uri = URI.create(normalized);
            if (uri.getScheme() == null || uri.getHost() == null) {
                throw new InvalidRequestException("Please provide a valid absolute URL");
            }
        } catch (IllegalArgumentException exception) {
            throw new InvalidRequestException("Please provide a valid absolute URL");
        }

        return normalized;
    }

    private LocalDateTime validateExpiration(LocalDateTime expirationDate) {
        if (expirationDate != null && !expirationDate.isAfter(LocalDateTime.now())) {
            throw new InvalidRequestException("expirationDate must be in the future");
        }
        return expirationDate;
    }

    private String normalizeCustomCode(String customCode) {
        if (customCode == null || customCode.isBlank()) {
            return null;
        }

        String normalized = customCode.trim();
        if (!normalized.matches("^[a-zA-Z0-9]{4,20}$")) {
            throw new InvalidRequestException("customCode must be 4-20 alphanumeric characters");
        }
        return normalized;
    }

    private String normalizeShortCodeForLookup(String shortCode) {
        if (shortCode == null || shortCode.isBlank() || !shortCode.matches("^[a-zA-Z0-9]{4,20}$")) {
            throw new ShortCodeNotFoundException("Short URL not found");
        }
        return shortCode.trim();
    }

    private long nextCounterValue() {
        try {
            Long value = redisTemplate.opsForValue().increment(appProperties.getRedis().getCounterKey());
            if (value == null) {
                throw new IllegalStateException("Redis counter returned null");
            }
            return value;
        } catch (RedisConnectionFailureException exception) {
            long fallbackValue = localFallbackCounter.incrementAndGet();
            log.warn("Redis is unavailable. Falling back to local counter for development only. Counter={}", fallbackValue);
            return fallbackValue;
        }
    }

    private Optional<CachedUrlPayload> getCachedPayload(String shortCode) {
        try {
            String rawPayload = redisTemplate.opsForValue().get(cacheKey(shortCode));
            if (rawPayload == null || rawPayload.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(rawPayload, CachedUrlPayload.class));
        } catch (RedisConnectionFailureException exception) {
            log.warn("Redis unavailable during redirect lookup. Falling back to database lookup.");
            return Optional.empty();
        } catch (JsonProcessingException exception) {
            log.warn("Could not parse cached URL payload for short code {}", shortCode);
            evictCache(shortCode);
            return Optional.empty();
        }
    }

    private void cacheMapping(UrlMapping mapping) {
        try {
            CachedUrlPayload payload = new CachedUrlPayload(mapping.getLongUrl(), mapping.getExpiresAt());
            String rawPayload = objectMapper.writeValueAsString(payload);
            Duration ttl = resolveCacheTtl(mapping.getExpiresAt());
            if (ttl.isZero() || ttl.isNegative()) {
                return;
            }
            redisTemplate.opsForValue().set(cacheKey(mapping.getShortCode()), rawPayload, ttl);
        } catch (RedisConnectionFailureException exception) {
            log.warn("Redis unavailable while caching short code {}", mapping.getShortCode());
        } catch (JsonProcessingException exception) {
            log.warn("Could not serialize cache payload for short code {}", mapping.getShortCode());
        }
    }

    private void evictCache(String shortCode) {
        try {
            redisTemplate.delete(cacheKey(shortCode));
        } catch (RedisConnectionFailureException exception) {
            log.warn("Redis unavailable while evicting cache for short code {}", shortCode);
        }
    }

    // FIX: was a DB read + write (repository.findByShortCode + repository.save).
    // Now just a Redis INCR — O(1), no DB involved.
    // ClickCountSyncService periodically flushes these Redis counts to the DB.
    private void incrementClickCount(String shortCode) {
        try {
            redisTemplate.opsForValue().increment(clickCountKey(shortCode));
        } catch (RedisConnectionFailureException e) {
            log.warn("Redis unavailable while incrementing click count for {}", shortCode);
        }
    }

    private Duration resolveCacheTtl(LocalDateTime expiresAt) {
        Duration defaultTtl = Duration.ofMinutes(appProperties.getRedis().getCacheTtlMinutes());
        if (expiresAt == null) {
            return defaultTtl;
        }

        Duration untilExpiration = Duration.between(LocalDateTime.now(), expiresAt);
        if (untilExpiration.isNegative() || untilExpiration.isZero()) {
            return Duration.ZERO;
        }
        return untilExpiration.compareTo(defaultTtl) < 0 ? untilExpiration : defaultTtl;
    }

    private boolean isExpired(LocalDateTime expiresAt) {
        return expiresAt != null && !expiresAt.isAfter(LocalDateTime.now());
    }

    private String cacheKey(String shortCode) {
        return "url-shortener:redirect:" + shortCode;
    }

    private String clickCountKey(String shortCode) {
        return "url-shortener:clicks:" + shortCode;
    }
}
