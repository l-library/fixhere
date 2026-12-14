package com.fixhere.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class OpenApiConfig {
    @Bean
    OpenAPI openApi() {
        return new OpenAPI().info(new Info().title("FixHere API").version("v1")
                .description("Reporter endpoints require an authenticated session and the campus directory. "
                        + "See API.md for CSRF and integration requirements."));
    }
}
