package com.fixhere.config;

import java.io.IOException;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import tools.jackson.databind.ObjectMapper;
import com.fixhere.identity.Account;
import com.fixhere.identity.AccountPrincipal;
import com.fixhere.identity.AccountRepository;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        // PBKDF2 supports the 8–64 character policy even above BCrypt's 72 UTF-8 byte limit.
        var encoder = new DelegatingPasswordEncoder("pbkdf2@SpringSecurity_v5_8", Map.of(
                "pbkdf2@SpringSecurity_v5_8", Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8()));
        // Existing accounts store unprefixed BCrypt hashes; keep their passwords usable.
        encoder.setDefaultPasswordEncoderForMatches(new BCryptPasswordEncoder());
        return encoder;
    }

    @Bean
    UserDetailsService userDetailsService(AccountRepository accounts) {
        return username -> accounts.findByUsername(username)
                .filter(Account::isEnabled)
                .map(account -> new AccountPrincipal(account.getId(), account.getUsername(),
                        account.getPasswordHash(), account.getCredentialsVersion(),
                        account.getRoles().stream()
                                .map(role -> (org.springframework.security.core.GrantedAuthority)
                                        new org.springframework.security.core.authority.SimpleGrantedAuthority(
                                                "ROLE_" + role.name()))
                                .toList()))
                .orElseThrow(() -> new UsernameNotFoundException("Account is unknown or disabled."));
    }

    @Bean
    AuthenticationManager authenticationManager(UserDetailsService userDetailsService, PasswordEncoder encoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(encoder);
        return new ProviderManager(provider);
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    CsrfTokenRepository csrfTokenRepository() {
        // Session-backed token: /auth/csrf hands it to the same-origin SPA.
        return new org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository();
    }

    @Bean
    SessionAuthenticationStrategy sessionAuthenticationStrategy(CsrfTokenRepository repository) {
        return new CompositeSessionAuthenticationStrategy(java.util.List.of(
                new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(repository)));
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper mapper,
                                            SecurityContextRepository contextRepository,
                                            CsrfTokenRepository csrfRepository,
                                            AccountRepository accounts) throws Exception {
        return http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/v1/system/status", "/api/v1/openapi", "/api/v1/openapi/**",
                                "/api/docs", "/api/swagger-ui/**", "/actuator/health", "/actuator/health/**",
                                "/api/v1/auth/csrf", "/api/v1/auth/login")
                        .permitAll()
                        // All business APIs (A identity/locations/files + B reporting) require a session.
                        // A single /api/v1/** rule covers every module and cannot be bypassed by a new path.
                        .requestMatchers("/api/v1/**").access((authentication, context) -> {
                            var current = authentication.get();
                            if (!current.isAuthenticated()
                                    || !(current.getPrincipal() instanceof AccountPrincipal principal)
                                    || !accounts.currentCredentialsVersion(principal.getAccountId())
                                            .filter(version -> version == principal.getCredentialsVersion())
                                            .isPresent()) {
                                throw new InsufficientAuthenticationException(
                                        "An enabled account with current credentials is required.");
                            }
                            return new AuthorizationDecision(true);
                        })
                        .anyRequest().denyAll())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .securityContext(context -> context.securityContextRepository(contextRepository))
                .csrf(csrf -> csrf.csrfTokenRepository(csrfRepository))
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
