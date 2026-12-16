package com.fixhere;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class FoundationIT {
    @Container
    static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:17.12-alpine")
            .withDatabaseName("fixhere").withUsername("fixhere");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired Flyway flyway;
    @Autowired MockMvc mvc;

    @Test
    void migrationCreatesTheFoundationAndSharedTicketTables() {
        assertThat(jdbc.queryForList("select version from public.flyway_schema_history where success = true", String.class))
                .contains("1", "2", "3", "4");
        assertThat(jdbc.queryForObject("select count(*) from information_schema.schemata where schema_name = 'fixhere'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForList("select table_name from information_schema.tables where table_schema = 'fixhere'",
                String.class)).contains("ticket", "repair_result", "ticket_event", "ticket_comment", "ticket_follow",
                "account", "account_role", "repair_scope", "managed_area",
                "area", "repair_category", "campus_map", "map_marker", "stored_file", "repair_policy");
    }

    @Test
    void migrationHistoryStaysInPublicWhenTheUserNamedSchemaExists() {
        // PostgreSQL search_path starts with "$user". Creating schema fixhere must not move history on restart.
        assertThat(flyway.getConfiguration().getDefaultSchema()).isEqualTo("public");
        int appliedMigrations = flyway.info().applied().length;
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForObject("select count(*) from public.flyway_schema_history where success = true",
                Integer.class)).isEqualTo(appliedMigrations);
    }

    @Test
    void anUntrustedSessionPrincipalDoesNotGrantReportAccess() throws Exception {
        mvc.perform(get("/api/v1/reports/options")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/reports/options").with(user("without-directory")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }

    @Test
    void databaseReadinessAndStatusAreAvailableWithoutAi() throws Exception {
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/api/v1/system/status")).andExpect(status().isOk())
                .andExpect(jsonPath("$.stage").value("SKELETON"));
    }

    @Test
    void openApiDescribesTheActualEndpoint() throws Exception {
        mvc.perform(get("/api/v1/openapi")).andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("FixHere API"))
                .andExpect(jsonPath("$.paths['/api/v1/tickets'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/system/status'].get").exists());
        mvc.perform(get("/api/docs")).andExpect(status().isFound())
                .andExpect(redirectedUrl("/api/swagger-ui/index.html"));
        mvc.perform(get("/api/swagger-ui/index.html")).andExpect(status().isOk());
        mvc.perform(get("/api/swagger-ui/swagger-initializer.js")).andExpect(status().isOk());
    }
}
