package com.example.demo.deprecation;

import com.example.partnerapi.web.ApiDeprecated;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** A deprecated endpoint, outside the scanned package: only imported by {@code DeprecationTest}. */
@RestController
public class LegacyController {

    /** @return a constant */
    @GetMapping("/v1/legacy-ping")
    @PreAuthorize("isAuthenticated()")
    @ApiDeprecated(since = "2026-12-31", sunset = "2027-06-30", link = "https://developer.example.com/migrations/legacy-ping")
    public Map<String, String> ping() {
        return Map.of("pong", "legacy");
    }
}
