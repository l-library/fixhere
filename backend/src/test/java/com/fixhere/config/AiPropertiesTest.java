package com.fixhere.config;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class AiPropertiesTest {
    @Test
    void allowsUnconfiguredAiAndRedactsCredentials() {
        var settings = new AiProperties(URI.create("https://api.openai.com/v1"), "", "test-secret",
                Duration.ofSeconds(10));
        assertThat(settings.toString()).doesNotContain("test-secret");
    }

    @Test
    void rejectsInvalidUrlsAndTimeouts() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new AiProperties(URI.create("file:///tmp/model"), "", "", Duration.ofSeconds(10)));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new AiProperties(URI.create("https://name:password@example.com"), "", "", Duration.ofSeconds(10)));
        for (Duration invalid : new Duration[]{Duration.ZERO, Duration.ofSeconds(-1), Duration.ofSeconds(61)}) {
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new AiProperties(URI.create("https://example.com/v1"), "", "", invalid));
        }
    }
}
