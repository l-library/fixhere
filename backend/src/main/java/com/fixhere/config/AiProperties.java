package com.fixhere.config;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.constraints.NotNull;

/** Configuration only. No model requests or application AI features exist yet. */
@Validated
@ConfigurationProperties("fixhere.ai")
public record AiProperties(@NotNull URI baseUrl, String model, String apiKey,
                           @NotNull Duration timeout) {
    public AiProperties {
        if (baseUrl == null || !baseUrl.isAbsolute()
                || !("https".equals(baseUrl.getScheme()) || "http".equals(baseUrl.getScheme()))
                || baseUrl.getHost() == null || baseUrl.getUserInfo() != null) {
            throw new IllegalArgumentException("AI base URL must be an absolute HTTP(S) URL without credentials");
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()
                || timeout.compareTo(Duration.ofSeconds(60)) > 0) {
            throw new IllegalArgumentException("AI timeout must be greater than zero and at most 60 seconds");
        }
    }

    @Override
    public String toString() {
        return "AiProperties[credentials=REDACTED]";
    }
}
