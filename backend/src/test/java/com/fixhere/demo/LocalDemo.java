package com.fixhere.demo;

import com.fixhere.FixHereApplication;
import com.fixhere.config.AiProperties;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.password.PasswordEncoder;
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

    /** Use real A rows and the production directory, not a second authentication/authorization model. */
    @Bean
    CommandLineRunner demoFixtures(JdbcTemplate jdbc, PasswordEncoder encoder) {
        return args -> {
            jdbc.update("""
                    INSERT INTO fixhere.account(id,username,display_name,password_hash,created_at,updated_at)
                    VALUES (?,'demo','演示账号',?,now(),now())
                    ON CONFLICT (id) DO UPDATE SET password_hash=excluded.password_hash, updated_at=now()
                    """, id(USER), encoder.encode(required("FIXHERE_DEMO_PASSWORD")));
            String[][] areas = {
                {"library", "图书馆", "图书馆共四层，各层分东区和西区，不使用教室编号。"},
                {"school", "第一教学楼", "教学楼设有带编号的教室、走廊和公共洗手间。"},
                {"canteen", "学生食堂", "限公共用餐区和出入口，不含厨房专业设备。"}
            };
            for (var area : areas) {
                jdbc.update("""
                        INSERT INTO fixhere.area(id,name,background,created_at,updated_at) VALUES (?,?,?,now(),now())
                        ON CONFLICT (id) DO NOTHING
                        """, id(area[0]), area[1], area[2]);
            }
            for (var name : List.of("公共照明", "给排水", "门窗", "桌椅", "公共空调")) {
                jdbc.update("""
                        INSERT INTO fixhere.repair_category(id,name,created_at,updated_at) VALUES (?,?,now(),now())
                        ON CONFLICT (id) DO NOTHING
                        """, id(name), name);
            }
        };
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

    private static UUID id(String key) {
        return UUID.nameUUIDFromBytes(("fixhere-b-demo:" + key).getBytes(StandardCharsets.UTF_8));
    }
}
