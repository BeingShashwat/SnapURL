package com.example.counterapproach.dto;

import java.time.LocalDateTime;

public record CachedUrlPayload(String longUrl, LocalDateTime expiresAt) {
}
