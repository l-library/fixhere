package com.fixhere.demo;

import com.fixhere.FixHereApplication;
import com.fixhere.config.AiProperties;
import com.fixhere.tickets.ReportDirectory;
import com.fixhere.tickets.ReportDirectory.Area;
import com.fixhere.tickets.ReportDirectory.Category;
import com.fixhere.tickets.ReportDirectory.Reporter;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.StaticHeadersWriter;

/** Explicit test-classpath entry point. No demo credentials or directory in the application jar. */
@TestConfiguration(proxyBeanMethods = false)
public class LocalDemo {
    private static final String USER = "demo";
    private static final Pattern LOCAL_DB = Pattern.compile(
            "jdbc:postgresql://127\\.0\\.0\\.1:([1-9][0-9]{0,4})/fixhere_b_demo_v3");

    public static void main(String[] args) {
        String url = required("DB_URL");
        var match = LOCAL_DB.matcher(url);
        if (!match.matches() || Integer.parseInt(match.group(1)) > 65535) {
            throw new IllegalArgumentException("DB_URL must point to fixhere_b_demo_v3 on 127.0.0.1");
        }
        required("POSTGRES_USER");
        required("POSTGRES_PASSWORD");
        required("FIXHERE_DEMO_PASSWORD");
        String port = System.getenv().getOrDefault("SERVER_PORT", "18081");
        // Use fixed launch arguments so inherited settings cannot redirect the listener or migrations.
        new SpringApplication(FixHereApplication.class, LocalDemo.class).run(
                "--server.address=127.0.0.1", "--server.port=" + port, "--management.server.port=" + port,
                "--server.servlet.session.cookie.name=FIXHERE_B_DEMO_V3",
                "--server.tomcat.use-relative-redirects=true", "--spring.datasource.url=" + url,
                "--spring.datasource.hikari.jdbc-url=" + url, "--spring.flyway.url=" + url,
                "--spring.flyway.user=${POSTGRES_USER}", "--spring.flyway.password=${POSTGRES_PASSWORD}");
    }

    private static String required(String key) {
        var value = System.getenv(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException(key + " is required");
        return value;
    }

    @Bean
    InMemoryUserDetailsManager demoUsers() {
        var encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
        var user = User.withUsername(USER).password(encoder.encode(required("FIXHERE_DEMO_PASSWORD")))
                .roles("USER").build();
        return new InMemoryUserDetailsManager(user);
    }

    @Bean
    @Order(1)
    SecurityFilterChain demoLogin(HttpSecurity http, AiProperties ai) throws Exception {
        return http.securityMatcher("/login", "/logout", "/default-ui.css")
                .headers(headers -> headers
                        .addHeaderWriter(new StaticHeadersWriter("X-FixHere-Demo-Version", "3"))
                        .addHeaderWriter(new StaticHeadersWriter("X-FixHere-Demo", ai.configured() ? "ai-enabled" : "manual")))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .formLogin(login -> login.defaultSuccessUrl("/reports", true))
                .logout(logout -> logout.logoutSuccessUrl("/login?logout"))
                .build();
    }

    @Bean
    ReportDirectory demoDirectory() {
        var areas = List.of(
                new Area(id("library"), "图书馆", "图书馆共四层，各层分东区和西区，不使用教室编号。"),
                new Area(id("school"), "第一教学楼", "教学楼设有带编号的教室、走廊和公共洗手间。"),
                new Area(id("canteen"), "学生食堂", "限公共用餐区和出入口，不含厨房专业设备。"));
        var categories = List.of("公共照明", "给排水", "门窗", "桌椅", "公共空调").stream()
                .map(name -> new Category(id(name), name)).toList();
        var reporter = new Reporter(id(USER), areas, categories);
        return new ReportDirectory() {
            @Override
            public Optional<Reporter> resolve(Authentication session) {
                return session != null && session.isAuthenticated() && USER.equals(session.getName())
                        ? Optional.of(reporter) : Optional.empty();
            }

            @Override
            public void lockAccountsForUpdate(Collection<UUID> accountIds) {
                // The single test account has immutable grants.
            }

            @Override
            public void lockActiveReferences(UUID areaId, UUID categoryId) {
                // The in-memory demo catalog is immutable, so references cannot be disabled concurrently.
            }
        };
    }

    // Keep the same demo account and location references across restarts.
    private static UUID id(String key) {
        return UUID.nameUUIDFromBytes(("fixhere-b-demo:" + key).getBytes(StandardCharsets.UTF_8));
    }
}
