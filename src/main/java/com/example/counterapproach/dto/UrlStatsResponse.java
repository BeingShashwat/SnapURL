package com.example.counterapproach.dto;

import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class UrlStatsResponse {

    private String shortCode;
    private String shortUrl;
    private String longUrl;
    private boolean customCode;
    private long clickCount;
    private LocalDateTime createdAt;
    private LocalDateTime expiresAt;
    private LocalDateTime lastAccessedAt;
    private boolean expired;
}
