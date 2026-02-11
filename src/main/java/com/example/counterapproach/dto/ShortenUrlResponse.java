package com.example.counterapproach.dto;

import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class ShortenUrlResponse {

    private String shortCode;
    private String shortUrl;
    private String longUrl;
    private boolean customCode;
    private LocalDateTime expirationDate;
}
