package com.fixhere.config;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.constraints.NotNull;

/** Server-side configuration for optional reporting assistance. */
@Validated
@ConfigurationProperties("fixhere.ai")
public record AiProperties(URI baseUrl, String model, String apiKey,
                           @NotNull Duration timeout) {
    @ConstructorBinding
    private AiProperties(String baseUrl, String model, String apiKey, Duration timeout) {
        this(StringUtils.hasText(baseUrl) ? URI.create(baseUrl.strip()) : null, model, apiKey, timeout);
    }

    public AiProperties {
        if (baseUrl != null && baseUrl.toString().isBlank()) baseUrl = null;
        if (baseUrl != null && (baseUrl.getHost() == null || baseUrl.getUserInfo() != null
                || baseUrl.getQuery() != null || baseUrl.getFragment() != null
                || !("https".equalsIgnoreCase(baseUrl.getScheme()) || localHttp(baseUrl)))) {
            throw new IllegalArgumentException("Use an HTTPS AI base URL without credentials, query or fragment");
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()
                || timeout.compareTo(Duration.ofSeconds(60)) > 0) {
            throw new IllegalArgumentException("AI timeout must be greater than zero and at most 60 seconds");
        }
    }

    public boolean configured() {
        return baseUrl != null && StringUtils.hasText(model) && StringUtils.hasText(apiKey);
    }

    private static boolean localHttp(URI url) {
        return "http".equalsIgnoreCase(url.getScheme()) && ("127.0.0.1".equals(url.getHost())
                || "localhost".equalsIgnoreCase(url.getHost()) || "[::1]".equals(url.getHost()));
    }

    public URI chatEndpoint() {
        if (baseUrl == null) throw new IllegalStateException("No AI base URL configured");
        String address = baseUrl.toString().replaceFirst("/+$", "");
        return URI.create(address.endsWith("/chat/completions") ? address : address + "/chat/completions");
    }

    @Override
    public String toString() {
        return "AiProperties[credentials=REDACTED]";
    }
}
