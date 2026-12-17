package com.fixhere.tickets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fixhere.identity.AccountPrincipal;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {"fixhere.ai.base-url=", "fixhere.ai.api-key=",
        "fixhere.bootstrap.admin.username="})
@AutoConfigureMockMvc
@Testcontainers
class ReminderIT {
    @Container static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:17.12-alpine");
    @TempDir static Path storage;
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
        registry.add("fixhere.storage.directory", () -> storage.toString());
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    private UUID area, category;
    private AccountPrincipal reporter, technician, second, manager, outsider;

    @BeforeEach void fixtures() {
        area = area();
        category = category();
        reporter = account();
        technician = account("TECHNICIAN");
        second = account("TECHNICIAN");
        manager = account("AREA_ADMIN");
        outsider = account();
        jdbc.update("insert into fixhere.managed_area values (?,?)", manager.getAccountId(), area);
        jdbc.update("insert into fixhere.repair_scope values (?,?,?)", technician.getAccountId(), area, category);
        jdbc.update("insert into fixhere.repair_scope values (?,?,?)", second.getAccountId(), area, category);
        jdbc.update("update fixhere.repair_policy set active_ticket_limit=5");
    }

    @Test void unclaimedReminderAppearsOnlyForAreaManagerAfterOneHourAndRepeatsHourly() throws Exception {
        UUID id = submit();
        jdbc.update("update fixhere.ticket set created_at=now() - interval '30 minutes' where id=?", id);
        reminders(manager).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));

        jdbc.update("update fixhere.ticket set created_at=now() - interval '61 minutes' where id=?", id);
        reminders(manager).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].ticketId").value(id.toString()))
                .andExpect(jsonPath("$.items[0].status").value("UNCLAIMED"))
                .andExpect(jsonPath("$.items[0].areaName").value("提醒测试区域"))
                .andExpect(jsonPath("$.items[0].categoryName").value("提醒测试类别"))
                .andExpect(jsonPath("$.items[0].firstReminderAt").exists())
                .andExpect(jsonPath("$.items[0].lastReminderAt").exists())
                .andExpect(jsonPath("$.items[0].nextReminderAt").exists())
                .andExpect(jsonPath("$.items[0].repeatMinutes").value(60));
        for (var actor : List.of(reporter, technician, outsider)) {
            reminders(actor).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        }
    }

    @Test void ticketViewsExposeFirstReminderAtUsingCurrentStageAndHideWhenClosedOrDisabled() throws Exception {
        UUID id = submit();
        JsonNode detail = body(mvc.perform(get("/api/v1/tickets/" + id).with(user(reporter)))
                .andExpect(status().isOk()));
        Instant createdAt = Instant.parse(detail.get("createdAt").stringValue());
        assertEquals(createdAt.plus(Duration.ofHours(1)),
                Instant.parse(detail.get("firstReminderAt").stringValue()));
        mvc.perform(get("/api/v1/tickets/mine").with(user(reporter))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].firstReminderAt").value(createdAt.plus(Duration.ofHours(1)).toString()));

        mutate(post("/api/v1/tickets/" + id + "/claim"), technician, Map.of("expectedVersion", 0))
                .andExpect(status().isOk());
        Instant stageStarted = jdbc.queryForObject("""
                select occurred_at from fixhere.ticket_event where ticket_id=? and type='CLAIMED'
                """, Timestamp.class, id).toInstant();
        detail = body(mvc.perform(get("/api/v1/tickets/" + id).with(user(reporter)))
                .andExpect(status().isOk()));
        assertEquals(stageStarted.plus(Duration.ofHours(4)),
                Instant.parse(detail.get("firstReminderAt").stringValue()));

        jdbc.update("update fixhere.area set enabled=false where id=?", area);
        mvc.perform(get("/api/v1/tickets/" + id).with(user(reporter))).andExpect(status().isOk())
                .andExpect(jsonPath("$.firstReminderAt").isEmpty());
        jdbc.update("update fixhere.area set enabled=true where id=?", area);

        String result = repair(id, technician, 1);
        mutate(post("/api/v1/tickets/" + id + "/acceptance"), reporter,
                Map.of("repairResultId", result, "decision", "ACCEPT", "reason", "", "expectedVersion", 2))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/tickets/" + id).with(user(reporter))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.firstReminderAt").isEmpty());
        mvc.perform(get("/api/v1/tickets/mine").with(user(reporter))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("CLOSED"))
                .andExpect(jsonPath("$.items[0].firstReminderAt").isEmpty());
    }

    @Test void inProgressReminderFollowsCurrentAssigneeAndResetsAfterReassignment() throws Exception {
        UUID id = submit();
        mutate(post("/api/v1/tickets/" + id + "/claim"), technician, Map.of("expectedVersion", 0))
                .andExpect(status().isOk());
        jdbc.update("""
                update fixhere.ticket_event set occurred_at=now() - interval '5 hours'
                where ticket_id=? and type='CLAIMED'
                """, id);

        reminders(technician).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.items[0].repeatMinutes").value(120));
        reminders(manager).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        reminders(reporter).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        reminders(second).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));

        mutate(post("/api/v1/tickets/" + id + "/assignments"), manager,
                Map.of("assigneeId", second.getAccountId(), "reason", "复检", "expectedVersion", 1))
                .andExpect(status().isOk());
        for (var actor : List.of(technician, second, manager)) {
            reminders(actor).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        }
        jdbc.update("""
                update fixhere.ticket_event set occurred_at=now() - interval '5 hours'
                where ticket_id=? and type='REASSIGNED'
                """, id);
        reminders(second).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        reminders(manager).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        reminders(technician).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test void pendingAcceptanceReminderTargetsReporterAndManagerUntilClosed() throws Exception {
        UUID id = submit();
        mutate(post("/api/v1/tickets/" + id + "/claim"), technician, Map.of("expectedVersion", 0))
                .andExpect(status().isOk());
        String result = repair(id, technician, 1);
        jdbc.update("update fixhere.repair_result set created_at=now() - interval '25 hours' where id=?",
                UUID.fromString(result));

        for (var actor : List.of(reporter, manager)) {
            reminders(actor).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.items[0].status").value("PENDING_ACCEPTANCE"))
                    .andExpect(jsonPath("$.items[0].repeatMinutes").value(1440));
        }
        reminders(technician).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        reminders(outsider).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));

        mutate(post("/api/v1/tickets/" + id + "/acceptance"), reporter,
                Map.of("repairResultId", result, "decision", "ACCEPT", "reason", "", "expectedVersion", 2))
                .andExpect(status().isOk());
        reminders(reporter).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        reminders(manager).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test void disabledReferencesAndRevokedManagerGrantHideReminders() throws Exception {
        UUID id = submit();
        jdbc.update("update fixhere.ticket set created_at=now() - interval '2 hours' where id=?", id);
        reminders(manager).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));

        jdbc.update("update fixhere.area set enabled=false where id=?", area);
        reminders(manager).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        jdbc.update("update fixhere.area set enabled=true where id=?", area);

        jdbc.update("delete from fixhere.account_role where account_id=? and role='AREA_ADMIN'",
                manager.getAccountId());
        reminders(manager).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"duty", "scope", "pairedScope"})
    void revokedTechnicianQualificationHidesReminderButPreservesHistory(String revoked) throws Exception {
        UUID id = dueInProgress();
        reminders(technician).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));

        if (revoked.equals("duty")) {
            jdbc.update("delete from fixhere.account_role where account_id=? and role='TECHNICIAN'",
                    technician.getAccountId());
        } else {
            jdbc.update("delete from fixhere.repair_scope where account_id=?", technician.getAccountId());
            if (revoked.equals("pairedScope")) {
                jdbc.update("insert into fixhere.repair_scope values (?,?,?)",
                        technician.getAccountId(), area, category());
                jdbc.update("insert into fixhere.repair_scope values (?,?,?)",
                        technician.getAccountId(), area(), category);
            }
        }

        reminders(technician).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0)).andExpect(jsonPath("$.items").isEmpty());
        reminders(manager).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/v1/tickets/" + id).with(user(technician)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.version").value(1));
    }

    @Test void revokedTechnicianStillReceivesReminderThroughIndependentAreaManagementGrant() throws Exception {
        dueInProgress();
        jdbc.update("insert into fixhere.account_role values (?,'AREA_ADMIN')", technician.getAccountId());
        jdbc.update("insert into fixhere.managed_area values (?,?)", technician.getAccountId(), area);
        reminders(technician).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));

        jdbc.update("delete from fixhere.account_role where account_id=? and role='TECHNICIAN'",
                technician.getAccountId());
        jdbc.update("delete from fixhere.repair_scope where account_id=?", technician.getAccountId());
        reminders(technician).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));

        jdbc.update("delete from fixhere.managed_area where account_id=?", technician.getAccountId());
        reminders(technician).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    private UUID dueInProgress() throws Exception {
        UUID id = submit();
        mutate(post("/api/v1/tickets/" + id + "/claim"), technician, Map.of("expectedVersion", 0))
                .andExpect(status().isOk());
        jdbc.update("""
                update fixhere.ticket_event set occurred_at=now() - interval '5 hours'
                where ticket_id=? and type='CLAIMED'
                """, id);
        return id;
    }

    private ResultActions reminders(AccountPrincipal actor) throws Exception {
        return mvc.perform(get("/api/v1/reminders").with(user(actor)));
    }

    private UUID submit() throws Exception {
        return UUID.fromString(body(mutate(post("/api/v1/tickets"), reporter, Map.of("areaId", area, "categoryId", category,
                "title", "提醒测试工单", "originalDescription", "灯管闪烁", "description", "灯管闪烁",
                "locationText", "二楼走廊"))).get("id").stringValue());
    }

    private String repair(UUID id, AccountPrincipal actor, long version) throws Exception {
        return body(mutate(post("/api/v1/tickets/" + id + "/repair-results"), actor,
                Map.of("description", "更换灯管", "expectedVersion", version)))
                .get("repairResultId").stringValue();
    }

    private ResultActions mutate(MockHttpServletRequestBuilder request, AccountPrincipal actor, Object form) throws Exception {
        return mvc.perform(request.with(user(actor)).with(csrf()).contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(form)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private UUID area() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into fixhere.area(id,name,created_at,updated_at) values (?,'提醒测试区域',now(),now())", id);
        return id;
    }

    private UUID category() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into fixhere.repair_category(id,name,created_at,updated_at) values (?,'提醒测试类别',now(),now())", id);
        return id;
    }

    private AccountPrincipal account(String... roles) {
        UUID id = UUID.randomUUID();
        String name = "reminder_" + id;
        jdbc.update("insert into fixhere.account(id,username,display_name,password_hash,created_at,updated_at) values (?,?,'隔离测试','unused',now(),now())", id, name);
        for (String role : roles) jdbc.update("insert into fixhere.account_role values (?,?)", id, role);
        return new AccountPrincipal(id, name, "unused", List.of());
    }
}
