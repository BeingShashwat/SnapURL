package com.example.counterapproach.controller;

import com.example.counterapproach.dto.ShortenUrlRequest;
import com.example.counterapproach.dto.ShortenUrlResponse;
import com.example.counterapproach.dto.UrlStatsResponse;
import com.example.counterapproach.service.UrlShortenerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/url")
public class UrlApiController {

    private final UrlShortenerService urlShortenerService;

    public UrlApiController(UrlShortenerService urlShortenerService) {
        this.urlShortenerService = urlShortenerService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ShortenUrlResponse shortenUrl(@Valid @RequestBody ShortenUrlRequest request) {
        return urlShortenerService.createShortUrl(request);
    }

    // Note: GET /v1/url/{shortCode} is already mapped in RedirectController and
    // redirects to the long URL. The stats endpoint uses the /stats suffix to
    // avoid conflicting with that redirect behaviour.
    @GetMapping("/{shortCode:[a-zA-Z0-9]{4,20}}/stats")
    public UrlStatsResponse getStats(@PathVariable String shortCode) {
        return urlShortenerService.getStats(shortCode);
    }

    @DeleteMapping("/{shortCode:[a-zA-Z0-9]{4,20}}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteShortUrl(@PathVariable String shortCode) {
        urlShortenerService.deleteShortUrl(shortCode);
    }
}
