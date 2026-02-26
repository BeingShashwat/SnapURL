package com.example.counterapproach.controller;

import com.example.counterapproach.service.UrlShortenerService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.servlet.view.RedirectView;

@Controller
public class RedirectController {

    private final UrlShortenerService urlShortenerService;

    public RedirectController(UrlShortenerService urlShortenerService) {
        this.urlShortenerService = urlShortenerService;
    }

    @GetMapping("/{shortCode:[a-zA-Z0-9]{4,20}}")
    public RedirectView redirectFromRoot(@PathVariable String shortCode) {
        return redirect(shortCode);
    }

    @GetMapping("/v1/url/{shortCode:[a-zA-Z0-9]{4,20}}")
    public RedirectView redirectFromApiPath(@PathVariable String shortCode) {
        return redirect(shortCode);
    }

    private RedirectView redirect(String shortCode) {
        String longUrl = urlShortenerService.resolveLongUrl(shortCode);
        RedirectView redirectView = new RedirectView(longUrl);
        redirectView.setExposeModelAttributes(false);
        return redirectView;
    }
}
