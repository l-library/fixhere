package com.fixhere.config;

import java.io.IOException;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper mapper) throws Exception {
        return http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/v1/system/status", "/api/v1/openapi", "/api/v1/openapi/**",
                                "/api/docs", "/api/swagger-ui/**", "/actuator/health", "/actuator/health/**")
                        .permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/reports/csrf", "/api/v1/reports/options",
                                "/api/v1/tickets/mine", "/api/v1/tickets/*", "/api/v1/tickets/*/comments",
                                "/api/v1/ticket-summaries", "/api/v1/ticket-summaries/*").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/tickets", "/api/v1/reports/assistance",
                                "/api/v1/tickets/*/comments").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/tickets/*/follow").authenticated()
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/tickets/*/follow").authenticated()
                        .anyRequest().denyAll())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .requestCache(cache -> cache.disable())
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable())
                // Keep the session-bound CSRF check on every business mutation.
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) -> writeProblem(mapper,
                                request, response, 401, "Unauthorized", "AUTHENTICATION_REQUIRED"))
                        .accessDeniedHandler((request, response, error) -> writeProblem(mapper,
                                request, response, 403, "Forbidden", "ACCESS_DENIED")))
                .build();
    }

    private static void writeProblem(ObjectMapper mapper, HttpServletRequest request,
                                     HttpServletResponse response, int status,
                                     String title, String code) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        mapper.writeValue(response.getOutputStream(), Map.of(
                "type", "about:blank", "title", title, "status", status,
                "detail", "The request is not permitted.", "instance", request.getRequestURI(), "code", code));
    }
}
