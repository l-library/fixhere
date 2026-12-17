package com.fixhere.tickets;

import com.fixhere.identity.AccountPrincipal;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.sql.Timestamp; import javax.imageio.ImageIO;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real services, grants, HTTP commits and PostgreSQL locks. No enclosing test transaction or AI. */
@SpringBootTest(properties = {"fixhere.ai.base-url=", "fixhere.ai.api-key=", "fixhere.bootstrap.admin.username="})
@AutoConfigureMockMvc
@Testcontainers
class MaintenanceIT {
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
    @Autowired PlatformTransactionManager transactions;
    private UUID area, otherArea, category, otherCategory;
    private AccountPrincipal reporter, technician, second, manager, system, outsider;

    @BeforeEach void fixtures() {
        jdbc.update("update fixhere.repair_policy set active_ticket_limit=5");
        area = area(); otherArea = area(); category = category(); otherCategory = category();
        reporter = account(); technician = account("TECHNICIAN"); second = account("TECHNICIAN");
        manager = account("AREA_ADMIN"); system = account("SYSTEM_ADMIN"); outsider = account();
        scope(technician, area, category); scope(technician, otherArea, otherCategory); scope(second, area, category);
        jdbc.update("insert into fixhere.managed_area values (?,?)", manager.getAccountId(), area);
    }

    @Test void completeTwoRoundWorkflowKeepsReportingViewsAndReadOnlyHistoryConsistent() throws Exception {
        UUID id = submit(area, category);
        mutate(post(path(id, "claim")), technician, version(0)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        String result1 = repair(id, technician, 1, "首轮更换灯管");
        acceptance(id, reporter, result1, "REJECT", "仍然闪烁", 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS")).andExpect(jsonPath("$.pendingRepairResultId").isEmpty());
        mutate(post(path(id, "assignments")), manager, Map.of("assigneeId", second.getAccountId(), "reason", "复检电路", "expectedVersion", 3))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(4));
        jdbc.update("delete from fixhere.account_role where account_id=?", technician.getAccountId());
        jdbc.update("delete from fixhere.repair_scope where account_id=?", technician.getAccountId());
        getTicket(id, technician).andExpect(status().isOk())
                .andExpect(jsonPath("$.reporterName").value(displayName(reporter)))
                .andExpect(jsonPath("$.areaName").value("测试区域"))
                .andExpect(jsonPath("$.categoryName").value("测试类别"));
        read(path(id, "repair-results"), technician).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].submittedByName").value(displayName(technician)));
        mutate(post(path(id, "comments")), technician, Map.of("content", "历史查看不授予写权限")).andExpect(status().isForbidden());
        String result2 = repair(id, second, 4, "复检电路，更换驱动器");
        acceptance(id, reporter, result1, "ACCEPT", "", 5).andExpect(status().isConflict());
        acceptance(id, manager, result2, "ACCEPT", "", 5).andExpect(status().isBadRequest());
        acceptance(id, manager, result2, "ACCEPT", "现场复检照明稳定", 5).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(6)).andExpect(jsonPath("$.status").value("CLOSED"));
        getTicket(id, reporter).andExpect(status().isOk()).andExpect(jsonPath("$.pendingRepairResultId").isEmpty())
                .andExpect(jsonPath("$.description").value("照明持续闪烁"))
                .andExpect(jsonPath("$.assigneeName").value(displayName(second)));
        read(path(id, "repair-results") + "?size=1&page=1", technician).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.items[0].id").value(result2))
                .andExpect(jsonPath("$.items[0].submittedByName").value(displayName(second)));
        read(path(id, "events"), technician).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(7))
                .andExpect(jsonPath("$.items[0].actorName").value(displayName(reporter)))
                .andExpect(jsonPath("$.items[1].assigneeName").value(displayName(technician)))
                .andExpect(jsonPath("$.items[2].repairResultId").value(result1)).andExpect(jsonPath("$.items[6].type").value("ACCEPTED"));
        read("/api/v1/tickets/mine", reporter).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].status").value("CLOSED"));
        read("/api/v1/ticket-summaries/" + id, outsider).andExpect(status().isOk())
                .andExpect(jsonPath("$.reporterId").doesNotExist()).andExpect(jsonPath("$.description").value("照明持续闪烁"));
        for (var actor : List.of(system, outsider)) {
            getTicket(id, actor).andExpect(status().isNotFound());
            read(path(id, "events"), actor).andExpect(status().isNotFound());
            read(path(id, "repair-results"), actor).andExpect(status().isNotFound());
        }
        mutate(patch(path(id, "priority")), manager, Map.of("priority", "HIGH", "expectedVersion", 6)).andExpect(status().isConflict());
    }

    @Test void repairAttachmentsAreBoundPerResultAndDownloadReusesTicketReadPermission() throws Exception {
        UUID id = submit(area, category);
        mutate(post(path(id, "claim")), technician, version(0)).andExpect(status().isOk());
        UUID first = upload(technician, "first.png");
        UUID secondFile = upload(technician, "second.png");
        String result1 = repairWithAttachments(id, technician, 1, "首轮带图修复", List.of(secondFile, first));
        var ordered = List.of(first, secondFile).stream().map(UUID::toString).sorted().toList();
        getTicket(id, reporter).andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingRepairResult.submittedByName").value(displayName(technician)))
                .andExpect(jsonPath("$.pendingRepairResult.attachmentIds.length()").value(2))
                .andExpect(jsonPath("$.pendingRepairResult.attachmentIds[0]").value(ordered.get(0)))
                .andExpect(jsonPath("$.pendingRepairResult.attachmentIds[1]").value(ordered.get(1)));
        mvc.perform(get("/api/v1/tickets/" + id + "/attachments/" + first).with(user(reporter)))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("first.png")));
        for (var actor : List.of(technician, second, manager)) {
            mvc.perform(get("/api/v1/tickets/" + id + "/attachments/" + first).with(user(actor)))
                    .andExpect(status().isOk());
        }
        AccountPrincipal follower = account();
        jdbc.update("insert into fixhere.ticket_follow(account_id,ticket_id) values (?,?)", follower.getAccountId(), id);
        for (var actor : List.of(outsider, system, follower)) {
            mvc.perform(get("/api/v1/tickets/" + id + "/attachments/" + first).with(user(actor)))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        }
        UUID otherTicket = submit(area, category);
        mvc.perform(get("/api/v1/tickets/" + otherTicket + "/attachments/" + first).with(user(reporter)))
                .andExpect(status().isNotFound());

        acceptance(id, reporter, result1, "REJECT", "复检仍异常", 2).andExpect(status().isOk());
        mutate(post(path(id, "assignments")), manager, Map.of("assigneeId", second.getAccountId(),
                "reason", "复检", "expectedVersion", 3)).andExpect(status().isOk());
        jdbc.update("delete from fixhere.account_role where account_id=?", technician.getAccountId());
        jdbc.update("delete from fixhere.repair_scope where account_id=?", technician.getAccountId());
        mvc.perform(get("/api/v1/tickets/" + id + "/attachments/" + first).with(user(technician)))
                .andExpect(status().isOk());
        UUID third = upload(second, "second-round.png");
        String result2 = repairWithAttachments(id, second, 4, "二轮修复", List.of(third));
        read(path(id, "repair-results"), reporter).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(result1))
                .andExpect(jsonPath("$.items[0].attachmentIds.length()").value(2))
                .andExpect(jsonPath("$.items[1].id").value(result2))
                .andExpect(jsonPath("$.items[1].attachmentIds.length()").value(1))
                .andExpect(jsonPath("$.items[1].attachmentIds[0]").value(third.toString()));
        mvc.perform(get("/api/v1/tickets/" + id + "/attachments/" + first).with(user(technician)))
                .andExpect(status().isOk());
        acceptance(id, manager, result2, "ACCEPT", "现场复核正常", 5).andExpect(status().isOk());
        mutate(put("/api/v1/accounts/" + technician.getAccountId() + "/enabled"), system, Map.of("enabled", false))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/tickets/" + id + "/attachments/" + first).with(user(technician)))
                .andExpect(status().isUnauthorized());
    }

    @Test void attachmentBindingFailuresRollbackResultEventAndBinding() throws Exception {
        UUID id = submit(area, category);
        mutate(post(path(id, "claim")), technician, version(0)).andExpect(status().isOk());
        UUID others = upload(second, "others.png");
        mutate(post(path(id, "repair-results")), technician, Map.of("description", "不能绑定他人文件",
                "expectedVersion", 1, "attachmentIds", List.of(others)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        assertState(id, "IN_PROGRESS", 1, 0, 2);
        assertThat(jdbc.queryForObject("select bound from fixhere.stored_file where id=?", Boolean.class, others)).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from fixhere.ticket_attachment where file_id=?", Integer.class, others)).isZero();
        UUID own = upload(technician, "own.png");
        String first = repairWithAttachments(id, technician, 1, "首轮修复", List.of(own));
        acceptance(id, reporter, first, "REJECT", "需要重做", 2).andExpect(status().isOk());
        mutate(post(path(id, "repair-results")), technician, Map.of("description", "不能再次绑定已用文件",
                "expectedVersion", 3, "attachmentIds", List.of(own)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertState(id, "IN_PROGRESS", 3, 1, 4);
        assertThat(jdbc.queryForObject("select count(*) from fixhere.ticket_attachment where file_id=?", Integer.class, own)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select bound from fixhere.stored_file where id=?", Boolean.class, own)).isTrue();
    }

    @Test void projectsTicketAndRepairResultAttachmentsByOwnerInStableOrder() throws Exception {
        UUID id = submit(area, category);
        mutate(post(path(id, "claim")), technician, version(0)).andExpect(status().isOk());
        String result1 = repair(id, technician, 1, "首轮修复");
        acceptance(id, reporter, result1, "REJECT", "仍异常", 2).andExpect(status().isOk());
        String result2 = repair(id, technician, 3, "二轮修复");

        Instant base = Instant.parse("2026-12-16T00:00:00Z");
        UUID ticketLate = new UUID(0, 3), ticketEarly = new UUID(0, 1), ticketMiddle = new UUID(0, 2);
        attachment(ticketLate, id, "TICKET", id, technician, base.plusSeconds(3));
        attachment(ticketEarly, id, "TICKET", id, technician, base.plusSeconds(1));
        attachment(ticketMiddle, id, "TICKET", id, technician, base.plusSeconds(2));
        UUID oldResult = new UUID(0, 4), pendingLow = new UUID(0, 5), pendingHigh = new UUID(0, 6);
        attachment(oldResult, id, "REPAIR_RESULT", UUID.fromString(result1), technician, base.plusSeconds(4));
        attachment(pendingHigh, id, "REPAIR_RESULT", UUID.fromString(result2), technician, base.plusSeconds(5));
        attachment(pendingLow, id, "REPAIR_RESULT", UUID.fromString(result2), technician, base.plusSeconds(5));
        UUID commentFile = new UUID(0, 7);
        attachment(commentFile, id, "COMMENT", UUID.randomUUID(), technician, base.plusSeconds(6));

        getTicket(id, reporter).andExpect(status().isOk())
                .andExpect(jsonPath("$.attachmentIds.length()").value(3))
                .andExpect(jsonPath("$.attachmentIds[0]").value(ticketEarly.toString()))
                .andExpect(jsonPath("$.attachmentIds[1]").value(ticketMiddle.toString()))
                .andExpect(jsonPath("$.attachmentIds[2]").value(ticketLate.toString()))
                .andExpect(jsonPath("$.pendingRepairResult.attachmentIds.length()").value(2))
                .andExpect(jsonPath("$.pendingRepairResult.attachmentIds[0]").value(pendingLow.toString()))
                .andExpect(jsonPath("$.pendingRepairResult.attachmentIds[1]").value(pendingHigh.toString()));
        read(path(id, "repair-results"), reporter).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(result1))
                .andExpect(jsonPath("$.items[0].attachmentIds[0]").value(oldResult.toString()))
                .andExpect(jsonPath("$.items[1].id").value(result2))
                .andExpect(jsonPath("$.items[1].attachmentIds.length()").value(2))
                .andExpect(jsonPath("$.items[1].attachmentIds[0]").value(pendingLow.toString()))
                .andExpect(jsonPath("$.items[1].attachmentIds[1]").value(pendingHigh.toString()));
    }

    @Test void poolAndManagedListsIntersectExactScopesBeforeFiltersAndPagination() throws Exception {
        UUID a = submit(area, category), b = submit(otherArea, otherCategory);
        submit(area, otherCategory); submit(otherArea, category);
        mutate(patch(path(a, "priority")), manager, Map.of("priority", "HIGH", "expectedVersion", 0))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        read("/api/v1/tickets/pool?size=1", technician).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.items[0].id").value(a.toString()));
        read("/api/v1/tickets/pool?size=1&page=1", technician).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(b.toString()));
        read("/api/v1/tickets/pool?areaId=" + area + "&categoryId=" + otherCategory, technician)
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        read("/api/v1/tickets/pool?status=CLOSED", technician).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        read("/api/v1/tickets/managed?areaId=" + otherArea, manager).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        read("/api/v1/tickets/managed", system).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        read("/api/v1/tickets/pool", outsider).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        read("/api/v1/tickets/assignee-options?areaId=" + area + "&categoryId=" + category, manager)
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].passwordHash").doesNotExist());
        read("/api/v1/tickets/assignee-options?areaId=" + area + "&categoryId=" + category, system).andExpect(status().isForbidden());
        read(path(a, "events"), manager).andExpect(status().isOk()).andExpect(jsonPath("$.items[1].previousPriority").value("NORMAL"))
                .andExpect(jsonPath("$.items[1].priority").value("HIGH"));
        // Repeated priority still produces an audited, versioned operation.
        mutate(patch(path(a, "priority")), manager, Map.of("priority", "HIGH", "expectedVersion", 1))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
    }

    @ParameterizedTest @ValueSource(strings = {"page=-1", "size=101", "sort=reporterId,asc", "sort=priority,bad", "priority=URGENT", "areaId=bad", "createdFrom=bad", "createdFrom=2026-01-02T00:00:00Z&createdTo=2026-01-01T00:00:00Z", "actorId=any"})
    void invalidListParametersAreRejected(String query) throws Exception {
        for (String view : List.of("pool", "assigned", "managed")) read("/api/v1/tickets/" + view + "?" + query, technician)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test void permissionsAndTrustBoundaryValidationLeaveNoPartialChanges() throws Exception {
        UUID id = submit(area, category);
        mutate(post(path(id, "claim")), reporter, version(0)).andExpect(status().isForbidden());
        mutate(post(path(id, "claim")), technician, Map.of("expectedVersion", 0, "actorId", reporter.getAccountId())).andExpect(status().isBadRequest());
        for (var bad : List.of(Map.of(), version(-1))) mutate(post(path(id, "claim")), technician, bad).andExpect(status().isBadRequest());
        mutate(post(path(id, "claim")), technician, version(9)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_TICKET_VERSION"));
        for (UUID target : List.of(outsider.getAccountId(), UUID.randomUUID())) mutate(post(path(id, "assignments")), manager,
                Map.of("assigneeId", target, "reason", "派单", "expectedVersion", 0)).andExpect(status().isBadRequest());
        mutate(post(path(id, "claim")), technician, version(0)).andExpect(status().isOk());
        mutate(post(path(id, "repair-results")), second, Map.of("description", "并非当前处理人", "expectedVersion", 1)).andExpect(status().isForbidden());
        for (String text : List.of(" ", "bad\u0000text", "x".repeat(5001))) mutate(post(path(id, "repair-results")), technician,
                Map.of("description", text, "expectedVersion", 1)).andExpect(status().isBadRequest());
        mutate(post(path(id, "repair-results")), technician, Map.of("description", "不静默丢附件", "expectedVersion", 1,
                "attachmentIds", List.of(UUID.randomUUID()))).andExpect(status().isBadRequest());
        mvc.perform(post(path(id, "repair-results")).with(user(technician)).contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(Map.of("description", "缺少CSRF", "expectedVersion", 1)))).andExpect(status().isForbidden());
        assertState(id, "IN_PROGRESS", 1, 0, 2);
    }

    @Test void selfAcceptanceIsDeniedEvenWithStackedReporterTechnicianAndManagerGrants() throws Exception {
        UUID id = submit(area, category);
        jdbc.update("insert into fixhere.account_role values (?,'TECHNICIAN'),(?,'AREA_ADMIN')", reporter.getAccountId(), reporter.getAccountId());
        scope(reporter, area, category);
        jdbc.update("insert into fixhere.managed_area values (?,?)", reporter.getAccountId(), area);
        mutate(post(path(id, "claim")), reporter, version(0)).andExpect(status().isOk());
        String result = repair(id, reporter, 1, "自行提交结果");
        for (String decision : List.of("ACCEPT", "REJECT")) acceptance(id, reporter, result, decision, "角色叠加不绕过", 2)
                .andExpect(status().isForbidden());
        acceptance(id, manager, result, "ACCEPT", "现场核验", 2).andExpect(status().isOk());
    }

    @Test void pendingCountsTowardsLimitAndAcceptanceReleasesCapacityButLoweringDoesNotRecallWork() throws Exception {
        jdbc.update("update fixhere.repair_policy set active_ticket_limit=1");
        UUID a = submit(area, category), b = submit(area, category);
        mutate(post(path(a, "claim")), technician, version(0)).andExpect(status().isOk());
        String result = repair(a, technician, 1, "已修复");
        mutate(post(path(b, "claim")), technician, version(0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVE_TICKET_LIMIT_REACHED"));
        mutate(post(path(b, "assignments")), manager, Map.of("assigneeId", technician.getAccountId(), "reason", "统一上限", "expectedVersion", 0))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACTIVE_TICKET_LIMIT_REACHED"));
        acceptance(a, reporter, result, "ACCEPT", "", 2).andExpect(status().isOk());
        mutate(post(path(b, "claim")), technician, version(0)).andExpect(status().isOk());
        UUID c = submit(area, category);
        mutate(post(path(c, "claim")), second, version(0)).andExpect(status().isOk());
        mutate(post(path(c, "assignments")), manager, Map.of("assigneeId", technician.getAccountId(), "reason", "转派同样受限", "expectedVersion", 1))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACTIVE_TICKET_LIMIT_REACHED"));
        getTicket(b, reporter).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
    }

    @ParameterizedTest @ValueSource(strings = {"area", "repair_category"})
    void inactiveReferencesFreezeAllFlowsButPreserveHistoryAndNonWorkflowActions(String table) throws Exception {
        UUID unclaimed = submit(area, category), progress = submit(area, category), pending = submit(area, category);
        mutate(post(path(progress, "claim")), technician, version(0)).andExpect(status().isOk());
        mutate(post(path(pending, "claim")), second, version(0)).andExpect(status().isOk());
        String result = repair(pending, second, 1, "等待验收");
        jdbc.update("update fixhere." + table + " set enabled=false where id=?", table.equals("area") ? area : category);
        mutate(post(path(unclaimed, "claim")), technician, version(0)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_TICKET_STATE"));
        mutate(post(path(progress, "assignments")), manager, Map.of("assigneeId", second.getAccountId(), "reason", "不能转派", "expectedVersion", 1)).andExpect(status().isConflict());
        mutate(post(path(progress, "repair-results")), technician, Map.of("description", "不能继续提交", "expectedVersion", 1)).andExpect(status().isConflict());
        for (String decision : List.of("ACCEPT", "REJECT")) acceptance(pending, reporter, result, decision, "引用停用", 2).andExpect(status().isConflict());
        assertState(unclaimed, "UNCLAIMED", 0, 0, 1); assertState(progress, "IN_PROGRESS", 1, 0, 2); assertState(pending, "PENDING_ACCEPTANCE", 2, 1, 3);
        read(path(pending, "events"), manager).andExpect(status().isOk());
        read(path(pending, "repair-results"), technician).andExpect(status().isOk());
        mutate(post(path(progress, "comments")), manager, Map.of("content", "停用期间沟通仍受原权限控制")).andExpect(status().isCreated());
        mutate(patch(path(progress, "priority")), manager, Map.of("priority", "LOW", "expectedVersion", 1)).andExpect(status().isOk());
        read("/api/v1/tickets/pool", technician).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test void disabledResultSubmitterDoesNotVetoOtherEligibleAcceptance() throws Exception {
        UUID id = submit(area, category);
        mutate(post(path(id, "claim")), technician, version(0)).andExpect(status().isOk());
        String result = repair(id, technician, 1, "账号停用前提交");
        mutate(put("/api/v1/accounts/" + technician.getAccountId() + "/enabled"), system, Map.of("enabled", false)).andExpect(status().isOk());
        getTicket(id, technician).andExpect(status().isUnauthorized());
        acceptance(id, reporter, result, "ACCEPT", "", 2).andExpect(status().isOk());
    }

    @Test void sameTicketRaceHasOneWinnerAndOneClaimAudit() throws Exception {
        UUID id = submit(area, category);
        var results = race(() -> claimResult(id, technician), () -> claimResult(id, second));
        assertThat(results.stream().map(r -> r.getResponse().getStatus())).containsExactlyInAnyOrder(200, 409);
        assertState(id, "IN_PROGRESS", 1, 0, 2);
    }

    @Test void differentTicketRaceForSameTechnicianCannotExceedCapacity() throws Exception {
        jdbc.update("update fixhere.repair_policy set active_ticket_limit=1");
        UUID a = submit(area, category), b = submit(area, category);
        var results = race(() -> claimResult(a, technician), () -> claimResult(b, technician));
        assertThat(results.stream().map(r -> r.getResponse().getStatus())).containsExactlyInAnyOrder(200, 409);
        assertThat(jdbc.queryForObject("select count(*) from fixhere.ticket where assignee_id=? and status='IN_PROGRESS'", Integer.class, technician.getAccountId())).isEqualTo(1);
        MvcResult failed = results.stream().filter(r -> r.getResponse().getStatus() == 409).findFirst().orElseThrow();
        assertThat(mapper.readTree(failed.getResponse().getContentAsString()).get("code").stringValue()).isEqualTo("ACTIVE_TICKET_LIMIT_REACHED");
    }

    @ParameterizedTest @ValueSource(strings = {"assign", "reassign"})
    void mixedAllocationsShareTheSamePersonnelCapacityLock(String operation) throws Exception {
        jdbc.update("update fixhere.repair_policy set active_ticket_limit=1");
        UUID claimed = submit(area, category), assigned = submit(area, category);
        long version = operation.equals("reassign") ? 1 : 0;
        if (version == 1) mutate(post(path(assigned, "claim")), second, version(0)).andExpect(status().isOk());
        var responses = race(() -> claimResult(claimed, technician), () -> {
            try {
                return mutate(post(path(assigned, "assignments")), manager,
                        Map.of("assigneeId", technician.getAccountId(), "reason", "混合竞争", "expectedVersion", version)).andReturn();
            } catch (Exception exception) { throw new AssertionError(exception); }
        });
        assertThat(responses.stream().map(result -> result.getResponse().getStatus())).containsExactlyInAnyOrder(200, 409);
        assertThat(jdbc.queryForObject("select count(*) from fixhere.ticket where assignee_id=? and status in ('IN_PROGRESS','PENDING_ACCEPTANCE')",
                Integer.class, technician.getAccountId())).isEqualTo(1);
    }

    @Test void lockTimeoutIsAnExplicitConflictAndDoesNotReplayTheWrite() throws Exception {
        UUID id = submit(area, category);
        try (var executor = Executors.newSingleThreadExecutor()) {
            new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                jdbc.queryForObject("select id from fixhere.account where id=? for update", UUID.class, technician.getAccountId());
                Future<MvcResult> request = executor.submit(() -> claimResult(id, technician));
                awaitDatabaseLockWait();
                try {
                    var response = request.get(8, TimeUnit.SECONDS).getResponse();
                    assertThat(response.getStatus()).isEqualTo(409);
                    assertThat(mapper.readTree(response.getContentAsString()).get("code").stringValue()).isEqualTo("TICKET_LOCK_CONFLICT");
                } catch (Exception exception) { throw new AssertionError(exception); }
            });
        }
        assertState(id, "UNCLAIMED", 0, 0, 1);
    }

    @ParameterizedTest @ValueSource(strings = {"disable", "revoke", "area", "category", "policy"})
    void waitingAllocationRechecksFreshAuthorizationReferencesAndLimit(String change) throws Exception {
        UUID id = submit(area, category);
        if (change.equals("policy")) {
            UUID active = submit(area, category);
            mutate(post(path(active, "claim")), technician, version(0)).andExpect(status().isOk());
        }
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<MvcResult> future = new TransactionTemplate(transactions).execute(tx -> {
                String sql = switch (change) {
                    case "area" -> "select id from fixhere.area where id=? for update";
                    case "category" -> "select id from fixhere.repair_category where id=? for update";
                    case "policy" -> "select singleton from fixhere.repair_policy where singleton=? for update";
                    default -> "select id from fixhere.account where id=? for update";
                };
                Object key = switch (change) { case "area" -> area; case "category" -> category; case "policy" -> true; default -> technician.getAccountId(); };
                jdbc.queryForObject(sql, Object.class, key);
                Future<MvcResult> request = executor.submit(() -> claimResult(id, technician));
                awaitDatabaseLockWait();
                switch (change) {
                    case "disable" -> jdbc.update("update fixhere.account set enabled=false where id=?", technician.getAccountId());
                    case "revoke" -> jdbc.update("delete from fixhere.account_role where account_id=?", technician.getAccountId());
                    case "area" -> jdbc.update("update fixhere.area set enabled=false where id=?", area);
                    case "category" -> jdbc.update("update fixhere.repair_category set enabled=false where id=?", category);
                    case "policy" -> jdbc.update("update fixhere.repair_policy set active_ticket_limit=1");
                    default -> throw new AssertionError();
                }
                return request;
            });
            var response = future.get(8, TimeUnit.SECONDS).getResponse();
            assertThat(response.getStatus()).isEqualTo(change.equals("disable") ? 401 : change.equals("revoke") ? 403 : 409);
            assertState(id, "UNCLAIMED", 0, 0, 1);
        }
    }

    @Test void persistenceFailureRollsBackTicketNewResultAndEventTogether() throws Exception {
        UUID id = submit(area, category);
        mutate(post(path(id, "claim")), technician, version(0)).andExpect(status().isOk());
        jdbc.execute("create function fixhere.reject_test_result_event() returns trigger language plpgsql as $$ begin if NEW.type='REPAIR_RESULT_SUBMITTED' then raise exception 'isolated rollback test'; end if; return NEW; end $$");
        jdbc.execute("create trigger reject_test_result_event before insert on fixhere.ticket_event for each row execute function fixhere.reject_test_result_event()");
        try {
            mutate(post(path(id, "repair-results")), technician, Map.of("description", "必须整体回滚", "expectedVersion", 1)).andExpect(status().isInternalServerError());
            assertState(id, "IN_PROGRESS", 1, 0, 2);
        } finally {
            jdbc.execute("drop trigger reject_test_result_event on fixhere.ticket_event");
            jdbc.execute("drop function fixhere.reject_test_result_event()");
        }
    }

    private void awaitDatabaseLockWait() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from pg_stat_activity where datname=current_database() and wait_event_type='Lock' and pid<>pg_backend_pid())", Boolean.class))) return;
            try { Thread.sleep(15); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
        }
        throw new AssertionError("The competing request did not reach a PostgreSQL row lock.");
    }
    private List<MvcResult> race(Supplier<MvcResult> left, Supplier<MvcResult> right) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> { barrier.await(3, TimeUnit.SECONDS); return left.get(); });
            var b = pool.submit(() -> { barrier.await(3, TimeUnit.SECONDS); return right.get(); });
            return List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        }
    }
    private MvcResult claimResult(UUID id, AccountPrincipal actor) {
        try { return mutate(post(path(id, "claim")), actor, version(0)).andReturn(); }
        catch (Exception e) { throw new AssertionError(e); }
    }
    private void assertState(UUID id, String state, long version, int results, int events) {
        assertThat(jdbc.queryForMap("select status,version from fixhere.ticket where id=?", id)).containsEntry("status", state).containsEntry("version", version);
        assertThat(jdbc.queryForObject("select count(*) from fixhere.repair_result where ticket_id=?", Integer.class, id)).isEqualTo(results);
        assertThat(jdbc.queryForObject("select count(*) from fixhere.ticket_event where ticket_id=?", Integer.class, id)).isEqualTo(events);
    }
    private ResultActions acceptance(UUID id, AccountPrincipal actor, String result, String decision, String reason, long version) throws Exception {
        return mutate(post(path(id, "acceptance")), actor, Map.of("repairResultId", result, "decision", decision, "reason", reason, "expectedVersion", version));
    }
    private String repair(UUID id, AccountPrincipal actor, long version, String description) throws Exception {
        return body(mutate(post(path(id, "repair-results")), actor, Map.of("description", description, "expectedVersion", version))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.version").value(version + 1))).get("repairResultId").stringValue();
    }
    private String repairWithAttachments(UUID id, AccountPrincipal actor, long version, String description, List<UUID> attachmentIds) throws Exception {
        return body(mutate(post(path(id, "repair-results")), actor, Map.of("description", description,
                "expectedVersion", version, "attachmentIds", attachmentIds))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.version").value(version + 1))).get("repairResultId").stringValue();
    }
    private UUID upload(AccountPrincipal actor, String name) throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
        var file = new MockMultipartFile("files", name, "image/png", bytes.toByteArray());
        return UUID.fromString(body(mvc.perform(multipart("/api/v1/files").file(file).with(user(actor)).with(csrf()))
                .andExpect(status().isCreated())).get(0).get("id").stringValue());
    }
    private UUID submit(UUID areaId, UUID categoryId) throws Exception {
        return UUID.fromString(body(mutate(post("/api/v1/tickets"), reporter, Map.of("areaId", areaId, "categoryId", categoryId,
                "title", "照明故障", "originalDescription", "原始现场说明", "description", "照明持续闪烁", "locationText", "二楼走廊"))
                .andExpect(status().isCreated())).get("id").stringValue());
    }
    private ResultActions read(String url, AccountPrincipal actor) throws Exception { return mvc.perform(get(url).with(user(actor))); }
    private ResultActions getTicket(UUID id, AccountPrincipal actor) throws Exception { return read("/api/v1/tickets/" + id, actor); }
    private ResultActions mutate(MockHttpServletRequestBuilder request, AccountPrincipal actor, Object form) throws Exception {
        return mvc.perform(request.with(user(actor)).with(csrf()).contentType(APPLICATION_JSON).content(mapper.writeValueAsBytes(form)));
    }
    private JsonNode body(ResultActions result) throws Exception { return mapper.readTree(result.andReturn().getResponse().getContentAsString()); }
    private static String path(UUID id, String action) { return "/api/v1/tickets/" + id + "/" + action; }
    private static Map<String, Object> version(long version) { return Map.of("expectedVersion", version); }
    private UUID area() { UUID id = UUID.randomUUID(); jdbc.update("insert into fixhere.area(id,name,created_at,updated_at) values (?,'测试区域',now(),now())", id); return id; }
    private UUID category() { UUID id = UUID.randomUUID(); jdbc.update("insert into fixhere.repair_category(id,name,created_at,updated_at) values (?,'测试类别',now(),now())", id); return id; }
    private AccountPrincipal account(String... roles) {
        UUID id = UUID.randomUUID(); String name = "workflow_" + id;
        jdbc.update("insert into fixhere.account(id,username,display_name,password_hash,created_at,updated_at) values (?,?,?, 'unused',now(),now())", id, name, "测试用户-" + id.toString().substring(0, 8));
        for (String role : roles) jdbc.update("insert into fixhere.account_role values (?,?)", id, role);
        return new AccountPrincipal(id, name, "unused", List.of());
    }
    private static String displayName(AccountPrincipal actor) {
        return "测试用户-" + actor.getAccountId().toString().substring(0, 8);
    }
    private void scope(AccountPrincipal actor, UUID areaId, UUID categoryId) { jdbc.update("insert into fixhere.repair_scope values (?,?,?)", actor.getAccountId(), areaId, categoryId); }
    private void attachment(UUID fileId, UUID ticketId, String kind, UUID ownerId, AccountPrincipal uploader, Instant at) {
        jdbc.update("insert into fixhere.stored_file(id,storage_key,original_name,media_type,size_bytes,uploader_id,bound,created_at) values (?,?,?,'image/png',1,?,true,?)",
                fileId, "attachment-" + fileId, "照片.png", uploader.getAccountId(), Timestamp.from(at));
        jdbc.update("insert into fixhere.ticket_attachment(file_id,ticket_id,owner_kind,owner_id,created_at) values (?,?,?,?,?)",
                fileId, ticketId, kind, ownerId, Timestamp.from(at));
    }
}
