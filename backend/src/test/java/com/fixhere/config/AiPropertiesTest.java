package com.fixhere.config;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import static org.assertj.core.api.Assertions.*;

class AiPropertiesTest {
    @Test
    void allowsUnconfiguredAiAndRedactsCredentials() {
        var settings = new AiProperties(URI.create("https://agi.tongji.edu.cn/v1"), "", "test-secret",
                Duration.ofSeconds(10));
        assertThat(settings.configured()).isFalse();
        assertThat(settings.toString()).doesNotContain("test-secret");
    }

    @Test
    void bindingRequiresAnExplicitDestinationEvenWhenModelAndKeyAreSet() {
        var source = new MapConfigurationPropertySource(Map.of("fixhere.ai.model", "test-model",
                "fixhere.ai.api-key", "test-key", "fixhere.ai.timeout", "25s"));
        for (String url : new String[]{null, "", "   ", "https://example.org/v1"}) {
            if (url != null) source.put("fixhere.ai.base-url", url);
            var settings = new Binder(source).bind("fixhere.ai", AiProperties.class).get();
            assertThat(settings.configured()).isEqualTo(url != null && !url.isBlank());
        }
    }

    @Test
    void acceptsCampusBaseUrlAndFullChatEndpointWithoutDuplicatingThePath() {
        for (String suffix : new String[]{"", "/", "/chat/completions", "/chat/completions/"}) {
            var settings = new AiProperties(URI.create("https://agi.tongji.edu.cn/v1" + suffix),
                    "DeepSeek-V4.1-Flash", "", Duration.ofSeconds(25));
            assertThat(settings.chatEndpoint()).isEqualTo(URI.create("https://agi.tongji.edu.cn/v1/chat/completions"));
        }
    }

    @Test
    void rejectsInvalidUrlsAndTimeouts() {
        for (String invalid : new String[]{"http://agi.tongji.edu.cn/v1", "https://example.com/?key=abc",
                "https://example.com/v1#fragment"}) {
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new AiProperties(URI.create(invalid), "", "", Duration.ofSeconds(25)));
        }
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
