package com.example.partnerapi.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Instant;
import java.util.List;

/**
 * Lifecycle of deprecated endpoints ({@code partner-api.deprecation.*}).
 *
 * @param brownouts planned windows before the sunset during which <b>every</b> deprecated
 *                  endpoint answers {@code 410}, exactly as it will after the sunset. Partners
 *                  that ignored the headers and e-mails find out during a short, announced window
 *                  instead of on sunset day.
 */
@ConfigurationProperties("partner-api.deprecation")
public record DeprecationSettings(@DefaultValue List<Window> brownouts) {

    /**
     * @param start inclusive
     * @param end   exclusive
     */
    public record Window(Instant start, Instant end) {

        /**
         * @param now instant to test
         * @return whether {@code now} is inside the window
         */
        public boolean contains(Instant now) {
            return !now.isBefore(start) && now.isBefore(end);
        }
    }
}
