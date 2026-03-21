package com.example.counterapproach.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.counterapproach.config.AppProperties;
import com.example.counterapproach.dto.ShortenUrlRequest;
import com.example.counterapproach.dto.ShortenUrlResponse;
import com.example.counterapproach.dto.UrlStatsResponse;
import com.example.counterapproach.entity.UrlMapping;
import com.example.counterapproach.exception.InvalidRequestException;
import com.example.counterapproach.exception.ShortCodeConflictException;
import com.example.counterapproach.exception.ShortCodeExpiredException;
import com.example.counterapproach.exception.ShortCodeNotFoundException;
import com.example.counterapproach.repository.UrlMappingRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class UrlShortenerServiceTest {

    @Mock private UrlMappingRepository repository;
    @Mock private StringRedisTemplate redisTemplate;
    @Mock private ValueOperations<String, String> valueOps;

    private UrlShortenerService service;

    @BeforeEach
    void setUp() {
        // Use a real ObjectMapper so cache serialisation tests work
        // without needing to mock every readValue / writeValueAsString call.
        ObjectMapper objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        AppProperties props = new AppProperties();
        // AppProperties.Redis defaults are fine (counterKey, cacheTtlMinutes, etc.)

        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        service = new UrlShortenerService(repository, redisTemplate, objectMapper, props);
    }

    // ── create ────────────────────────────────────────────────────────────────

    @Test
    void createShortUrl_validRequest_returnsShortUrl() {
        ShortenUrlRequest request = new ShortenUrlRequest();
        request.setLongUrl("https://example.com");

        when(valueOps.increment(anyString())).thenReturn(100001L);
        when(repository.saveAndFlush(any())).thenAnswer(inv -> {
            UrlMapping m = inv.getArgument(0);
            m.setCreatedAt(LocalDateTime.now());
            return m;
        });

        ShortenUrlResponse response = service.createShortUrl(request);

        assertThat(response.getLongUrl()).isEqualTo("https://example.com");
        assertThat(response.getShortCode()).isNotBlank();
        assertThat(response.getShortUrl()).startsWith("http://localhost:8080/");
    }

    @Test
    void createShortUrl_withCustomCode_usesCustomCode() {
        ShortenUrlRequest request = new ShortenUrlRequest();
        request.setLongUrl("https://example.com");
        request.setCustomCode("mylink");

        when(repository.existsByShortCode("mylink")).thenReturn(false);
        when(repository.saveAndFlush(any())).thenAnswer(inv -> {
            UrlMapping m = inv.getArgument(0);
            m.setCreatedAt(LocalDateTime.now());
            return m;
        });

        ShortenUrlResponse response = service.createShortUrl(request);

        assertThat(response.getShortCode()).isEqualTo("mylink");
        assertThat(response.isCustomCode()).isTrue();
    }

    @Test
    void createShortUrl_withDuplicateCustomCode_throwsConflict() {
        ShortenUrlRequest request = new ShortenUrlRequest();
        request.setLongUrl("https://example.com");
        request.setCustomCode("taken");

        when(repository.existsByShortCode("taken")).thenReturn(true);

        assertThatThrownBy(() -> service.createShortUrl(request))
                .isInstanceOf(ShortCodeConflictException.class)
                .hasMessageContaining("already exists");
    }

    @Test
    void createShortUrl_withPastExpirationDate_throwsInvalidRequest() {
        ShortenUrlRequest request = new ShortenUrlRequest();
        request.setLongUrl("https://example.com");
        request.setExpirationDate(LocalDateTime.now().minusDays(1));

        assertThatThrownBy(() -> service.createShortUrl(request))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("future");
    }

    // ── resolve ───────────────────────────────────────────────────────────────

    @Test
    void resolveLongUrl_onCacheMiss_queriesDatabase() {
        // No cached payload
        when(valueOps.get("url-shortener:redirect:abcd12")).thenReturn(null);

        UrlMapping mapping = buildMapping("abcd12", "https://example.com", null);
        when(repository.findByShortCode("abcd12")).thenReturn(Optional.of(mapping));
        when(repository.save(any())).thenReturn(mapping);

        String result = service.resolveLongUrl("abcd12");

        assertThat(result).isEqualTo("https://example.com");
        verify(repository).findByShortCode("abcd12");
    }

    @Test
    void resolveLongUrl_notFound_throwsNotFoundException() {
        when(valueOps.get(anyString())).thenReturn(null);
        when(repository.findByShortCode("abcd12")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.resolveLongUrl("abcd12"))
                .isInstanceOf(ShortCodeNotFoundException.class);
    }

    @Test
    void resolveLongUrl_withExpiredCode_throwsExpiredException() {
        when(valueOps.get(anyString())).thenReturn(null);

        UrlMapping mapping = buildMapping("abcd12", "https://example.com",
                LocalDateTime.now().minusHours(1)); // already expired
        when(repository.findByShortCode("abcd12")).thenReturn(Optional.of(mapping));

        assertThatThrownBy(() -> service.resolveLongUrl("abcd12"))
                .isInstanceOf(ShortCodeExpiredException.class);

        // DB write should NOT happen for expired URLs
        verify(repository, never()).save(any());
    }

    // ── delete ────────────────────────────────────────────────────────────────

    @Test
    void deleteShortUrl_existingCode_deletesFromDbAndEvictsCache() {
        UrlMapping mapping = buildMapping("abcd12", "https://example.com", null);
        when(repository.findByShortCode("abcd12")).thenReturn(Optional.of(mapping));

        service.deleteShortUrl("abcd12");

        verify(repository).delete(mapping);
        verify(redisTemplate).delete("url-shortener:redirect:abcd12");
        verify(redisTemplate).delete("url-shortener:clicks:abcd12");
    }

    @Test
    void deleteShortUrl_notFound_throwsNotFoundException() {
        when(repository.findByShortCode("abcd12")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.deleteShortUrl("abcd12"))
                .isInstanceOf(ShortCodeNotFoundException.class);
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private UrlMapping buildMapping(String shortCode, String longUrl, LocalDateTime expiresAt) {
        UrlMapping m = new UrlMapping();
        m.setShortCode(shortCode);
        m.setLongUrl(longUrl);
        m.setExpiresAt(expiresAt);
        m.setClickCount(0);
        m.setCreatedAt(LocalDateTime.now());
        return m;
    }
}
