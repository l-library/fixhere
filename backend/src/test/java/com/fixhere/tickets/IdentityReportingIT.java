package com.fixhere.tickets;

import com.fixhere.identity.Role;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real passwords, Session, CSRF, directory and PostgreSQL; no mocked business services or outer test transaction. */
@SpringBootTest(properties = {"fixhere.ai.base-url=", "fixhere.ai.api-key=", "fixhere.bootstrap.admin.username="})
@AutoConfigureMockMvc
@Testcontainers
class IdentityReportingIT {
    @Container
    static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:17.12-alpine");
    @TempDir static Path storage;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
        registry.add("fixhere.storage.directory", () -> storage.toString());
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired PasswordEncoder encoder;

    private static final String PASSWORD = "isolated-test-password";
    private String adminName;
    private String reporterName;
    private UUID reporterId;
    private UUID area;
    private UUID category;
    private MockHttpSession admin;
    private MockHttpSession reporter;

    @BeforeEach
    void fixtures() throws Exception {
        adminName = "admin_" + UUID.randomUUID();
        reporterName = "reporter_" + UUID.randomUUID();
        account(adminName, Role.SYSTEM_ADMIN);
        reporterId = account(reporterName);
        area = area();
        category = category();
        admin = login(adminName);
        reporter = login(reporterName);
    }

    @Test
    void csrfSessionRotationAndLogoutWorkWithoutSpecialClientTokenEncoding() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(Map.of("username", reporterName, "password", PASSWORD))))
                .andExpect(status().isForbidden());
        var session = new MockHttpSession();
        var token = csrf(session);
        String oldId = session.getId();
        mvc.perform(post("/api/v1/auth/login").session(session)
                        .with(request -> {
                            request.setRequestedSessionId(oldId);
                            request.setRequestedSessionIdValid(true);
                            return request;
                        })
                        .header(token.get("headerName").stringValue(), token.get("token").stringValue())
                        .contentType(APPLICATION_JSON).content(mapper.writeValueAsBytes(
                                Map.of("username", reporterName, "password", PASSWORD))))
                .andExpect(status().isNoContent());
        assertThat(session.getId()).isNotEqualTo(oldId);
        mvc.perform(post("/api/v1/tickets").session(session)
                        .header(token.get("headerName").stringValue(), token.get("token").stringValue())
                        .contentType(APPLICATION_JSON).content(mapper.writeValueAsBytes(form(area, category))))
                .andExpect(status().isForbidden());
        mutate(post("/api/v1/tickets"), session, form(area, category)).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/auth/logout").session(session)).andExpect(status().isForbidden());
        mutate(post("/api/v1/auth/logout"), session, null).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
        var other = new MockHttpSession();
        var otherToken = csrf(other);
        mvc.perform(post("/api/v1/tickets").session(reporter)
                        .header(otherToken.get("headerName").stringValue(), otherToken.get("token").stringValue())
                        .contentType(APPLICATION_JSON).content(mapper.writeValueAsBytes(form(area, category))))
                .andExpect(status().isForbidden());
    }

    @Test
    void passwordChangeInvalidatesEverySessionAndOldPasswordStopsWorking() throws Exception {
        var session = login(reporterName);
        mvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isOk());

        mutate(post("/api/v1/auth/change-password"), session,
                Map.of("currentPassword", PASSWORD, "newPassword", "a-brand-new-password"))
                .andExpect(status().isNoContent());

        // The very session that changed the password is now rejected (credential version bumped).
        mvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isUnauthorized());
        var relogin = new MockHttpSession();
        mutate(post("/api/v1/auth/login"), relogin,
                Map.of("username", reporterName, "password", PASSWORD))
                .andExpect(status().isUnauthorized());
        var after = new MockHttpSession();
        mutate(post("/api/v1/auth/login"), after,
                Map.of("username", reporterName, "password", "a-brand-new-password"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/auth/me").session(after)).andExpect(status().isOk());
    }

    @Test
    void adminResetInvalidatesTheTargetsSessionsButNotTheAdmins() throws Exception {
        String name = "reset_" + UUID.randomUUID();
        UUID target = account(name, Role.TECHNICIAN);
        var targetSession = login(name);
        mvc.perform(get("/api/v1/auth/me").session(targetSession)).andExpect(status().isOk());

        String newPassword = "密".repeat(64);
        mutate(post("/api/v1/accounts/" + target + "/reset-password"), admin,
                Map.of("newPassword", newPassword))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        mvc.perform(get("/api/v1/auth/me").session(targetSession)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/auth/me").session(admin)).andExpect(status().isOk());
        var after = new MockHttpSession();
        mutate(post("/api/v1/auth/login"), after, Map.of("username", name, "password", newPassword))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/auth/me").session(after)).andExpect(status().isOk());
    }

    @Test
    void adminCannotResetOwnPasswordOrInvalidateOwnSession() throws Exception {
        UUID adminId = jdbc.queryForObject("select id from fixhere.account where username=?", UUID.class, adminName);
        mutate(post("/api/v1/accounts/" + adminId + "/reset-password"), admin,
                Map.of("newPassword", "reset-without-current-password"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mvc.perform(get("/api/v1/auth/me").session(admin)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/auth/me").session(login(adminName))).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(ints = {25, 64})
    void legacyBCryptPasswordCanBeChangedToChineseAndUsedToLogin(int length) throws Exception {
        jdbc.update("update fixhere.account set password_hash=? where id=?",
                new BCryptPasswordEncoder().encode(PASSWORD), reporterId);
        var legacySession = login(reporterName);
        String password = "密".repeat(length);
        mutate(post("/api/v1/auth/change-password"), legacySession,
                Map.of("currentPassword", PASSWORD, "newPassword", password))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/auth/me").session(legacySession)).andExpect(status().isUnauthorized());

        var after = new MockHttpSession();
        mutate(post("/api/v1/auth/login"), after, Map.of("username", reporterName, "password", password))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/auth/me").session(after)).andExpect(status().isOk());
        mutate(post("/api/v1/auth/change-password"), after,
                Map.of("currentPassword", password, "newPassword", password))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mutate(post("/api/v1/auth/login"), new MockHttpSession(),
                Map.of("username", reporterName, "password", "密".repeat(length - 1) + "码"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void ordinaryAccountsNeedNoExtraDutyToLoginReportCommentAndFollow() throws Exception {
        String name = "created_" + UUID.randomUUID();
        var created = body(mutate(post("/api/v1/accounts"), admin, Map.of("username", name,
                        "displayName", "普通账号", "password", PASSWORD,
                        "roles", List.of(), "scopes", List.of(), "managedAreas", List.of()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.roles").isEmpty()));
        var session = login(name);
        mvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.roles").isEmpty());
        mvc.perform(get("/api/v1/reports/options").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.areas[?(@.id == '" + area + "')]").isNotEmpty());
        var ticket = body(mutate(post("/api/v1/tickets"), session, form(area, category))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.reporterId").value(created.get("id").stringValue())));
        String id = ticket.get("id").stringValue();
        assertThat(jdbc.queryForObject("select count(*) from fixhere.ticket_event where ticket_id=? and type='SUBMITTED'",
                Integer.class, UUID.fromString(id))).isEqualTo(1);
        mutate(post("/api/v1/tickets/" + id + "/comments"), session, Map.of("content", "补充位置"))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/tickets/" + id).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.reporterName").value("普通账号"))
                .andExpect(jsonPath("$.areaName").value("测试区域"))
                .andExpect(jsonPath("$.categoryName").value("测试类别"));
        mvc.perform(get("/api/v1/tickets/" + id + "/comments").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].authorName").value("普通账号"))
                .andExpect(jsonPath("$.items[0].mine").value(true));
        mutate(put("/api/v1/tickets/" + id + "/follow"), reporter, null).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/ticket-summaries/" + id).session(reporter)).andExpect(status().isOk())
                .andExpect(jsonPath("$.following").value(true));
        mvc.perform(get("/api/v1/tickets/" + id).session(reporter)).andExpect(status().isNotFound());
        // System administration does not grant ticket-reading rights.
        mvc.perform(get("/api/v1/tickets/" + id).session(admin)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/areas").with(user("untrusted-principal"))).andExpect(status().isUnauthorized());
    }

    @Test
    void ticketAndCommentPhotosAreAtomicAndNeverAppearInPublicSummaries() throws Exception {
        String tickets = "/api/v1/tickets";
        UUID own = upload(reporter);
        UUID foreign = upload(admin);
        var request = new HashMap<>(form(area, category));
        request.put("attachmentIds", List.of(own, foreign));
        mutate(post(tickets), reporter, request).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from fixhere.ticket where reporter_id=?",
                Integer.class, reporterId)).isZero();
        assertThat(jdbc.queryForObject("select bound from fixhere.stored_file where id=?", Boolean.class, own)).isFalse();
        request.put("attachmentIds", List.of(own, own));
        mutate(post(tickets), reporter, request).andExpect(status().isBadRequest());

        request.put("attachmentIds", List.of(own));
        var ticket = body(mutate(post(tickets), reporter, request).andExpect(status().isCreated()));
        String id = ticket.get("id").stringValue();
        String path = tickets + "/" + id;
        String comments = path + "/comments";
        UUID second = upload(reporter);
        mutate(post(comments), reporter, Map.of("content", "未成功", "attachmentIds", List.of(second, foreign)))
                .andExpect(status().isForbidden());
        mvc.perform(get(comments).session(reporter)).andExpect(jsonPath("$.items").isEmpty());
        assertThat(jdbc.queryForObject("select bound from fixhere.stored_file where id=?", Boolean.class, second)).isFalse();
        assertThat(ticket.at("/attachmentIds/0").stringValue()).isEqualTo(own.toString());
        mvc.perform(get(path).session(reporter)).andExpect(jsonPath("$.attachmentIds[0]").value(own.toString()));
        mutate(post(comments), reporter, Map.of("content", "重复绑定", "attachmentIds", List.of(own)))
                .andExpect(status().isBadRequest());
        mutate(post(comments), reporter, Map.of("content", "第二张", "attachmentIds", List.of(second)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.attachmentIds[0]").value(second.toString()));
        mvc.perform(get(comments).session(reporter)).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].attachmentIds[0]").value(second.toString()));
        mutate(put(path + "/follow"), admin, null).andExpect(status().isNoContent());
        var summary = body(mvc.perform(get("/api/v1/ticket-summaries/" + id).session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.attachmentIds").doesNotExist()));
        assertThat(summary.toString()).doesNotContain(own.toString(), second.toString(), "第二张");
        mvc.perform(get(comments).session(admin)).andExpect(status().isNotFound());
        String other = body(mutate(post(tickets), reporter, form(area, category))
                .andExpect(status().isCreated())).get("id").stringValue();
        for (UUID photo : List.of(own, second)) {
            String url = path + "/attachments/" + photo;
            mvc.perform(get(url).session(reporter)).andExpect(status().isOk())
                    .andExpect(content().contentType("image/png"))
                    .andExpect(header().exists("Content-Disposition"));
            mvc.perform(get(url).session(admin)).andExpect(status().isNotFound());
            mvc.perform(get(tickets + "/" + other + "/attachments/" + photo).session(reporter))
                    .andExpect(status().isNotFound());
        }
        mvc.perform(get(path + "/attachments/" + foreign).session(reporter)).andExpect(status().isNotFound());
        mutate(put("/api/v1/accounts/" + reporterId + "/enabled"), admin, Map.of("enabled", false))
                .andExpect(status().isOk());
        mvc.perform(get(path + "/attachments/" + own).session(reporter)).andExpect(status().isUnauthorized());
    }

    @Test
    void historicalTechnicianCanDownloadAfterReassignmentButCannotWriteOrUseADisabledSession() throws Exception {
        String techName = "tech_" + UUID.randomUUID(), managerName = "manager_" + UUID.randomUUID();
        UUID first = account(techName, Role.TECHNICIAN);
        UUID next = account("next_" + UUID.randomUUID(), Role.TECHNICIAN);
        UUID manager = account(managerName, Role.AREA_ADMIN);
        jdbc.update("insert into fixhere.managed_area values (?,?)", manager, area);
        jdbc.update("insert into fixhere.repair_scope values (?,?,?),(?,?,?)",
                first, area, category, next, area, category);
        var techSession = login(techName);
        var managerSession = login(managerName);
        UUID photo = upload(reporter);
        var request = new HashMap<>(form(area, category));
        request.put("attachmentIds", List.of(photo));
        String path = "/api/v1/tickets/" + body(mutate(post("/api/v1/tickets"), reporter, request)
                .andExpect(status().isCreated())).get("id").stringValue();
        String image = path + "/attachments/" + photo;
        mvc.perform(get(image).session(managerSession)).andExpect(status().isOk());
        mvc.perform(get(image).session(techSession)).andExpect(status().isOk());
        mutate(post(path + "/claim"), techSession, Map.of("expectedVersion", 0)).andExpect(status().isOk());
        mvc.perform(get(image).session(techSession)).andExpect(status().isOk());
        mutate(post(path + "/assignments"), managerSession, Map.of("assigneeId", next, "reason", "交接",
                "expectedVersion", 1)).andExpect(status().isOk());
        mutate(put("/api/v1/accounts/" + first + "/duties"), admin,
                Map.of("roles", List.of(), "scopes", List.of(), "managedAreas", List.of())).andExpect(status().isOk());
        mvc.perform(get(image).session(techSession)).andExpect(status().isOk());
        mutate(post(path + "/comments"), techSession, Map.of("content", "越权")).andExpect(status().isForbidden());
        mutate(put("/api/v1/accounts/" + first + "/enabled"), admin, Map.of("enabled", false))
                .andExpect(status().isOk());
        mvc.perform(get(image).session(techSession)).andExpect(status().isUnauthorized());
    }

    @Test
    void disabledOldSessionCannotReadOrUploadAndCannotLoginAgain() throws Exception {
        UUID file = upload(reporter);
        var ticket = body(mutate(post("/api/v1/tickets"), reporter, form(area, category))
                .andExpect(status().isCreated()));
        mutate(put("/api/v1/accounts/" + reporterId + "/enabled"), admin, Map.of("enabled", false))
                .andExpect(status().isOk());
        for (String path : List.of("/auth/me", "/areas", "/categories", "/map", "/markers", "/files/" + file,
                "/tickets/" + ticket.get("id").stringValue(), "/reports/options", "/ticket-summaries")) {
            mvc.perform(get("/api/v1" + path).session(reporter)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        }
        mutate(multipart("/api/v1/files").file(png()), reporter, null).andExpect(status().isUnauthorized());
        mutate(post("/api/v1/tickets"), reporter, form(area, category)).andExpect(status().isUnauthorized());
        mutate(post("/api/v1/auth/login"), new MockHttpSession(),
                Map.of("username", reporterName, "password", PASSWORD)).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"lossy.webp", "lossless.webp"})
    void webpUsesActualContentAndCanBeDownloadedAndDecoded(String name) throws Exception {
        byte[] image;
        try (var input = getClass().getResourceAsStream("/images/" + name)) {
            image = input.readAllBytes();
        }
        // Neither the supplied extension nor Content-Type determines the stored media type.
        var upload = new MockMultipartFile("files", "misleading.png", "image/png", image);
        var response = body(mutate(multipart("/api/v1/files").file(upload), reporter, null)
                .andExpect(status().isCreated()).andExpect(jsonPath("$[0].mediaType").value("image/webp")));
        byte[] downloaded = mvc.perform(get("/api/v1/files/" + response.get(0).get("id").stringValue()).session(reporter))
                .andExpect(status().isOk()).andExpect(content().contentType("image/webp"))
                .andExpect(content().bytes(image)).andReturn().getResponse().getContentAsByteArray();
        var decoded = ImageIO.read(new ByteArrayInputStream(downloaded));
        assertThat(decoded).isNotNull();
        assertThat(decoded.getWidth()).isEqualTo(2);
        assertThat(decoded.getHeight()).isEqualTo(2);
    }

    @Test
    void mapMarkerPersistsAndChangingTheMapRequiresReconfirmation() throws Exception {
        UUID first = upload(admin);
        UUID second = upload(admin);
        mutate(post("/api/v1/map"), admin, Map.of("fileId", first)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/map").session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.fileId").value(first.toString()));
        mutate(put("/api/v1/areas/" + area + "/marker"), admin, Map.of("xRatio", 0.25, "yRatio", 0.75))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/markers").session(reporter)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.areaId == '" + area + "' && @.confirmed == true)]").isNotEmpty());
        mvc.perform(get("/api/v1/files/" + first).session(reporter)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/files/" + second).session(reporter)).andExpect(status().isForbidden());
        mutate(post("/api/v1/map"), admin, Map.of("fileId", second)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/markers").session(reporter)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.areaId == '" + area + "' && @.confirmed == false)]").isNotEmpty());
        mutate(put("/api/v1/areas/" + area + "/marker"), admin, Map.of("xRatio", 0.5, "yRatio", 0.5))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select confirmed from fixhere.map_marker where area_id=?", Boolean.class, area)).isTrue();
    }

    @Test
    void pairedScopesRemainIndependentAndRevocationIsEffectiveInTheExistingSession() throws Exception {
        UUID otherArea = area();
        UUID otherCategory = category();
        String name = "tech_" + UUID.randomUUID();
        UUID tech = account(name, Role.TECHNICIAN);
        jdbc.update("insert into fixhere.repair_scope values (?,?,?),(?,?,?)",
                tech, area, category, tech, otherArea, otherCategory);
        var session = login(name);
        String allowed = body(mutate(post("/api/v1/tickets"), reporter, form(area, category))
                .andExpect(status().isCreated())).get("id").stringValue();
        String forbidden = body(mutate(post("/api/v1/tickets"), reporter, form(area, otherCategory))
                .andExpect(status().isCreated())).get("id").stringValue();
        mvc.perform(get("/api/v1/tickets/" + allowed).session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/tickets/" + forbidden).session(session)).andExpect(status().isNotFound());
        mutate(put("/api/v1/accounts/" + tech + "/duties"), admin,
                Map.of("roles", List.of(), "scopes", List.of(Map.of("areaId", area, "categoryId", category)),
                        "managedAreas", List.of(area))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/tickets/" + allowed).session(session)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.roles").isEmpty());
    }

    @Test
    void inactiveReferencesPreventNewReportsWithoutHidingExistingReports() throws Exception {
        String id = body(mutate(post("/api/v1/tickets"), reporter, form(area, category))
                .andExpect(status().isCreated())).get("id").stringValue();
        mutate(put("/api/v1/categories/" + category), admin, Map.of("name", "停用类别", "enabled", false))
                .andExpect(status().isOk());
        mutate(post("/api/v1/tickets"), reporter, form(area, category)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/tickets/" + id).session(reporter)).andExpect(status().isOk());
        mutate(post("/api/v1/tickets/" + id + "/comments"), reporter, Map.of("content", "历史补充"))
                .andExpect(status().isCreated());
        mutate(put("/api/v1/areas/" + area), admin, Map.of("name", "停用区域", "enabled", false))
                .andExpect(status().isOk());
        mutate(post("/api/v1/tickets"), reporter, form(area, category)).andExpect(status().isBadRequest());
    }

    private JsonNode csrf(MockHttpSession session) throws Exception {
        return body(mvc.perform(get("/api/v1/auth/csrf").session(session)).andExpect(status().isOk()));
    }

    private MockHttpSession login(String name) throws Exception {
        var session = new MockHttpSession();
        mutate(post("/api/v1/auth/login"), session, Map.of("username", name, "password", PASSWORD))
                .andExpect(status().isNoContent());
        return session;
    }

    private ResultActions mutate(AbstractMockHttpServletRequestBuilder<?> request, MockHttpSession session, Object input) throws Exception {
        var token = csrf(session);
        request.session(session).header(token.get("headerName").stringValue(), token.get("token").stringValue())
                .with(servlet -> {
                    servlet.setRequestedSessionId(session.getId());
                    servlet.setRequestedSessionIdValid(true);
                    return servlet;
                });
        if (input != null) request.contentType(APPLICATION_JSON).content(mapper.writeValueAsBytes(input));
        return mvc.perform(request);
    }

    private JsonNode body(ResultActions response) {
        return mapper.readTree(response.andReturn().getResponse().getContentAsByteArray());
    }

    private static MockMultipartFile png() throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return new MockMultipartFile("files", "valid.png", "image/png", bytes.toByteArray());
    }

    private UUID upload(MockHttpSession session) throws Exception {
        return UUID.fromString(body(mutate(multipart("/api/v1/files").file(png()), session, null)
                .andExpect(status().isCreated())).get(0).get("id").stringValue());
    }

    private UUID account(String name, Role... roles) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into fixhere.account(id,username,display_name,password_hash,created_at,updated_at)
                values (?,?,?, ?,now(),now())
                """, id, name, name, encoder.encode(PASSWORD));
        for (var role : roles) jdbc.update("insert into fixhere.account_role values (?,?)", id, role.name());
        return id;
    }

    private UUID area() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into fixhere.area(id,name,created_at,updated_at) values (?,'测试区域',now(),now())", id);
        return id;
    }

    private UUID category() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into fixhere.repair_category(id,name,created_at,updated_at) values (?,'测试类别',now(),now())", id);
        return id;
    }

    private Map<String, Object> form(UUID areaId, UUID categoryId) {
        return Map.of("areaId", areaId, "categoryId", categoryId, "title", "照明闪烁",
                "originalDescription", "原始输入", "description", "用户确认的描述", "locationText", "走廊");
    }
}
