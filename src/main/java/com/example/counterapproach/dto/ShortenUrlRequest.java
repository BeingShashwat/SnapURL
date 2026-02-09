package com.example.counterapproach.dto;

import jakarta.validation.constraints.NotBlank;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class ShortenUrlRequest {

    @NotBlank(message = "longUrl is required")
    private String longUrl;
    private String customCode;
    private LocalDateTime expirationDate;
}
