package com.example.counterapproach.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String baseUrl = "http://localhost:8080";
    private final Redis redis = new Redis();

    @Getter
    @Setter
    public static class Redis {
        private String counterKey = "url-shortener:global-counter";
        private long cacheTtlMinutes = 60;
    }
}
