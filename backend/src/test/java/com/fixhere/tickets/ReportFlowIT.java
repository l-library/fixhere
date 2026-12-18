package com.fixhere.tickets;

import static com.fixhere.tickets.ReportDirectory.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fixhere.ai.ReportAssistant;
import com.fixhere.identity.AccountPrincipal;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@Transactional
class ReportFlowIT {
    @Container
    static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:17.12-alpine")
            .withDatabaseName("fixhere").withUsername("fixhere");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
    }

    private static final String REPORTS = "/api/v1/reports";
    private static final String TICKETS = "/api/v1/tickets";
    private static final String SUMMARIES = "/api/v1/ticket-summaries";
    private static final Area HALL = new Area(UUID.randomUUID(), "教学楼", "三层");
    private static final Area LIBRARY = new Area(UUID.randomUUID(), "图书馆", null);
    private static final Category LIGHT = new Category(UUID.randomUUID(), "照明");
    private static final Category WATER = new Category(UUID.randomUUID(), "给排水");
    private static final String ORIGINAL = "门外一直闪，原文水管是误填";
    private static final String DESCRIPTION = "灯闪烁，工号1234，请联系 alice@example.invalid";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean JdbcClient queries;
    @Autowired EntityManager entities;
    @Autowired ObjectMapper mapper;
    @MockitoBean ReportAssistant assistant;
    @MockitoBean ReportDirectory directory;

    private final Map<String, Reporter> accounts = new HashMap<>();
    private final Map<String, AccountPrincipal> principals = new HashMap<>();

    @BeforeEach
    void directoryFixtures() {
        var areas = List.of(HALL, LIBRARY);
        var categories = List.of(LIGHT, WATER);
        for (String name : List.of("alice", "bob", "former")) {
            accounts.put(name, new Reporter(UUID.randomUUID(), areas, categories));
        }
        accounts.put("empty", new Reporter(UUID.randomUUID(), List.of(), List.of()));
        accounts.put("manager", new Reporter(UUID.randomUUID(), areas, categories, Set.of(), Set.of(HALL.id())));
        accounts.put("tech", new Reporter(UUID.randomUUID(), areas, categories,
                Set.of(new RepairScope(HALL.id(), LIGHT.id())), Set.of()));
        accounts.put("other", new Reporter(UUID.randomUUID(), areas, categories,
                Set.of(new RepairScope(HALL.id(), WATER.id()), new RepairScope(LIBRARY.id(), LIGHT.id())), Set.of()));
        when(directory.resolve(any())).thenAnswer(call ->
                Optional.ofNullable(accounts.get(call.getArgument(0, Authentication.class).getName())));
        areas.forEach(area -> jdbc.update("""
                INSERT INTO fixhere.area(id,name,background,created_at,updated_at) VALUES (?,?,?,now(),now())
                """, area.id(), area.name(), area.background()));
        categories.forEach(category -> jdbc.update("""
                INSERT INTO fixhere.repair_category(id,name,created_at,updated_at) VALUES (?,?,now(),now())
                """, category.id(), category.name()));
        accounts.forEach((name, reporter) -> {
            jdbc.update("""
                    INSERT INTO fixhere.account(id,username,display_name,password_hash,created_at,updated_at)
                    VALUES (?,?,?,'unused',now(),now())
                    """, reporter.accountId(), name, name);
            principals.put(name, new AccountPrincipal(reporter.accountId(), name, "unused", List.of()));
        });
    }

    private AccountPrincipal principal(String name) {
        return principals.get(name);
    }

    private UUID account(String name) {
        return accounts.get(name).accountId();
    }

    private Map<String, Object> form(Area area) {
        return new HashMap<>(Map.of("areaId", area.id(), "categoryId", LIGHT.id(), "title", "私人标题",
                "originalDescription", ORIGINAL, "description", DESCRIPTION, "locationText", "305 门口，找小李"));
    }

    private ResultActions write(String path, String actor, Object body) throws Exception {
        return mvc.perform(post(path).with(user(principal(actor))).with(csrf()).contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(body)));
    }

    private JsonNode body(ResultActions action) {
        return mapper.readTree(action.andReturn().getResponse().getContentAsByteArray());
    }

    private UUID submit(Area area) throws Exception {
        var result = write(TICKETS, "alice", form(area)).andExpect(status().isCreated());
        return UUID.fromString(body(result).get("id").stringValue());
    }

    @Test
    void realSessionCsrfAndServerDefaultsCreateOneSubmissionEvent() throws Exception {
        mvc.perform(get(REPORTS + "/options")).andExpect(status().isUnauthorized());
        mvc.perform(get(REPORTS + "/options").with(user(principal("empty"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.areas").isEmpty());
        byte[] payload = mapper.writeValueAsBytes(form(HALL));
        mvc.perform(post(TICKETS).with(user(principal("alice"))).contentType(APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());

        var session = new MockHttpSession();
        var csrf = body(mvc.perform(get(REPORTS + "/csrf").session(session).with(user(principal("alice"))))
                .andExpect(status().isOk()));
        var created = mvc.perform(post(TICKETS).session(session).with(user(principal("alice")))
                        .header(csrf.get("headerName").stringValue(), csrf.get("token").stringValue())
                        .contentType(APPLICATION_JSON).content(payload))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.reporterId").value(account("alice").toString()))
                .andExpect(jsonPath("$.status").value("UNCLAIMED")).andExpect(jsonPath("$.priority").value("NORMAL"))
                .andExpect(jsonPath("$.originalDescription").value(ORIGINAL))
                .andExpect(jsonPath("$.description").value(DESCRIPTION)).andExpect(jsonPath("$.version").value(0));
        UUID id = UUID.fromString(body(created).get("id").stringValue());
        var locks = inOrder(directory);
        locks.verify(directory).lockAccountsForUpdate(List.of(account("alice")));
        locks.verify(directory).resolve(any());
        locks.verify(directory).lockActiveReferences(HALL.id(), LIGHT.id());
        assertThat(jdbc.queryForList("""
                select actor_id from fixhere.ticket_event where ticket_id = ? and type = 'SUBMITTED'
                and from_status is null and to_status = 'UNCLAIMED' and priority = 'NORMAL'
                """, UUID.class, id)).containsExactly(account("alice"));
        verifyNoInteractions(assistant);
    }

    @Test
    void disabledAccountCannotReuseSessionOrSeeItsOwnReport() throws Exception {
        var id = submit(HALL);
        var session = new MockHttpSession();
        mvc.perform(get(TICKETS + "/{id}", id).session(session).with(user(principal("alice")))).andExpect(status().isOk());
        accounts.remove("alice");
        mvc.perform(get(REPORTS + "/csrf").session(session).with(user(principal("alice"))))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(TICKETS + "/{id}", id).session(session).with(user(principal("alice"))))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        write(TICKETS, "alice", form(HALL)).andExpect(status().isUnauthorized());
        mvc.perform(get(SUMMARIES + "/{id}", id).with(user(principal("alice")))).andExpect(status().isUnauthorized());
        mvc.perform(get(TICKETS + "/{id}", id).with(user(principal("manager")))).andExpect(status().isOk());
    }

    @Test
    void rejectsAnAccountDisabledWhileWaitingForItsLock() throws Exception {
        var alice = account("alice");
        doAnswer(invocation -> accounts.remove("alice")).when(directory).lockAccountsForUpdate(List.of(alice));
        write(TICKETS, "alice", form(HALL)).andExpect(status().isUnauthorized());
        verify(directory, never()).lockActiveReferences(any(), any());
        assertThat(jdbc.queryForObject("select count(*) from fixhere.ticket where reporter_id = ?", Long.class, alice))
                .isZero();
    }

    @Test
    void rejectsUnknownReferencesAndRechecksEnabledChoicesBeforeInserting() throws Exception {
        write(TICKETS, "empty", form(HALL)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("areaId"));
        var unknown = form(HALL);
        unknown.put("categoryId", UUID.randomUUID());
        write(TICKETS, "alice", unknown).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("categoryId"));
        doThrow(ReportFailure.invalid("categoryId")).when(directory).lockActiveReferences(HALL.id(), LIGHT.id());
        write(TICKETS, "alice", form(HALL)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(jdbc.queryForObject("select count(*) from fixhere.ticket where area_id = ?", Long.class, HALL.id()))
                .isZero();
    }

    @Test
    void reportersCanChooseInitialPriorityButInvalidValuesAreRejected() throws Exception {
        for (String priority : List.of("LOW", "NORMAL", "HIGH")) {
            var request = form(HALL);
            request.put("priority", priority);
            var created = body(write(TICKETS, "alice", request).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.priority").value(priority)));
            assertThat(jdbc.queryForObject("select priority from fixhere.ticket_event where ticket_id = ? and type = 'SUBMITTED'",
                    String.class, UUID.fromString(created.get("id").stringValue()))).isEqualTo(priority);
        }
        var request = form(HALL);
        request.put("priority", null);
        write(TICKETS, "alice", request).andExpect(status().isCreated()).andExpect(jsonPath("$.priority").value("NORMAL"));
        request.put("priority", "URGENT");
        write(TICKETS, "alice", request).andExpect(status().isBadRequest());
    }

    @Test
    void submissionRejectsForgedOwnershipAndWorkflowFields() throws Exception {
        var injected = Map.of("reporterId", account("bob"), "status", "CLOSED",
                "assigneeId", account("tech"), "version", 7, "attachmentIds", java.util.Collections.nCopies(6, UUID.randomUUID()));
        for (var field : injected.entrySet()) {
            var request = form(HALL);
            request.put(field.getKey(), field.getValue());
            write(TICKETS, "alice", request).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        verify(directory, never()).lockActiveReferences(any(), any());
    }

    @Test
    void validatesRequiredFieldsAndMaximumLengthsOnBothSidesOfTheBoundary() throws Exception {
        var limits = Map.of("title", 100, "locationText", 300, "originalDescription", 5000, "description", 5000);
        var max = form(HALL);
        limits.forEach((field, limit) -> max.put(field, "文".repeat(limit)));
        var created = body(write(TICKETS, "alice", max).andExpect(status().isCreated()));
        String comments = TICKETS + "/" + created.get("id").stringValue() + "/comments";
        write(comments, "alice", Map.of("content", "补".repeat(5000))).andExpect(status().isCreated());
        for (var field : limits.entrySet()) {
            for (String invalid : List.of(" ", "abc\0xyz", "文".repeat(field.getValue() + 1))) {
                var request = form(HALL);
                request.put(field.getKey(), invalid);
                write(TICKETS, "alice", request).andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.errors[0].field").value(field.getKey()));
            }
        }
        for (var invalid : List.of(Map.of("content", " "), Map.of("content", "x\0y"), Map.of("content", "补".repeat(5001)),
                Map.of("content", "补充", "authorId", account("bob")),
                Map.of("content", "补充", "attachmentIds", List.of(UUID.randomUUID())))) {
            write(comments, "alice", invalid).andExpect(status().isBadRequest());
        }
    }

    private static void assertSummary(JsonNode summary) {
        assertThat(summary.propertyNames()).containsExactlyInAnyOrder("id", "areaId", "categoryId", "status",
                "priority", "createdAt", "updatedAt", "title", "description", "locationText", "areaName", "categoryName", "following");
        assertThat(summary.get("title").stringValue()).contains("私人标题");
        assertThat(summary.get("description").stringValue()).contains("灯");
        assertThat(summary.get("locationText").stringValue()).contains("305 门口");
        assertThat(summary.toString()).doesNotContain(ORIGINAL, "修好了");
    }

    @Test
    void followingIsIdempotentAndNeverGrantsDetailOrCommentAccess() throws Exception {
        var id = submit(HALL);
        String path = TICKETS + "/" + id;
        write(path + "/comments", "alice", Map.of("content", "修好了")).andExpect(status().isCreated());
        mvc.perform(put(path + "/follow").with(user(principal("bob")))).andExpect(status().isForbidden());
        for (int i = 0; i < 2; i++) {
            mvc.perform(put(path + "/follow").with(user(principal("bob"))).with(csrf())).andExpect(status().isNoContent());
        }
        entities.clear(); // Compare list and detail at PostgreSQL timestamp precision.
        var list = body(mvc.perform(get(SUMMARIES).param("following", "true").with(user(principal("bob"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)));
        assertSummary(list.at("/items/0"));
        var detail = body(mvc.perform(get(SUMMARIES + "/{id}", id).with(user(principal("bob"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.following").value(true)));
        assertSummary(detail);
        assertThat(list.at("/items/0")).isEqualTo(detail);
        mvc.perform(get(SUMMARIES + "/{id}", id).with(user(principal("alice")))).andExpect(jsonPath("$.following").value(false));
        mvc.perform(get(TICKETS + "/mine").with(user(principal("bob")))).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(path).with(user(principal("bob")))).andExpect(status().isNotFound());
        mvc.perform(get(path + "/comments").with(user(principal("bob")))).andExpect(status().isNotFound());
        write(path + "/comments", "bob", Map.of("content", "你好")).andExpect(status().isNotFound());
        for (int i = 0; i < 2; i++) {
            mvc.perform(delete(path + "/follow").with(user(principal("bob"))).with(csrf())).andExpect(status().isNoContent());
        }
        mvc.perform(get(SUMMARIES).param("following", "true").with(user(principal("bob")))).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(path).with(user(principal("alice")))).andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.status").value("UNCLAIMED"));
        verifyNoInteractions(assistant);
    }

    @Test
    void commentsRequireExactScopePairOrLocalManagementAndArePagedPerTicket() throws Exception {
        var id = submit(HALL);
        String comments = TICKETS + "/" + id + "/comments";
        String other = TICKETS + "/" + submit(LIBRARY) + "/comments";
        write(comments, "tech", Map.of("content", "请确认灯的位置")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.authorId").value(account("tech").toString()));
        write(comments, "manager", Map.of("content", "位置已核实")).andExpect(status().isCreated());
        write(other, "other", Map.of("content", "另一个区域")).andExpect(status().isCreated());
        write(comments, "other", Map.of("content", "越权")).andExpect(status().isNotFound());
        write(other, "manager", Map.of("content", "越权")).andExpect(status().isNotFound());
        mvc.perform(get(comments).with(user(principal("tech"))).param("size", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items[0].mine").value(true));
        mvc.perform(get(comments).with(user(principal("tech"))).param("size", "1").param("page", "1"))
                .andExpect(jsonPath("$.items[0].content").value("位置已核实"))
                .andExpect(jsonPath("$.items[0].mine").value(false));
        mvc.perform(get(comments).with(user(principal("alice"))).param("size", "101")).andExpect(status().isBadRequest());
    }

    @Test
    void pastAssigneeOnlyReadsTheTicketTheyHandled() throws Exception {
        var id = submit(HALL);
        var other = submit(HALL);
        var ticket = entities.find(Ticket.class, id);
        entities.persist(ticket.claim(account("former"), ticket.getVersion()));
        entities.flush();
        entities.persist(ticket.assign(account("manager"), account("tech"), "交接", ticket.getVersion()));
        entities.flush();
        entities.clear();

        String path = TICKETS + "/" + id;
        write(path + "/comments", "tech", Map.of("content", "已接手")).andExpect(status().isCreated());
        mvc.perform(get(path).with(user(principal("former")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.canComment").value(false));
        mvc.perform(get(path + "/comments").with(user(principal("former")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].content").value("已接手"));
        write(path + "/comments", "former", Map.of("content", "越权")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(get(TICKETS + "/{id}", other).with(user(principal("former")))).andExpect(status().isNotFound());
        accounts.remove("former");
        mvc.perform(get(path).with(user(principal("former")))).andExpect(status().isUnauthorized());
    }

    private ResultActions assist() throws Exception {
        return write(REPORTS + "/assistance", "bob", new ReportDtos.AssistanceRequest(HALL.id(), "灯闪烁", "305"));
    }

    @Test
    void listDetailAndMatchesExposeTheSameUnfilteredPublicFields() throws Exception {
        var input = form(HALL);
        input.put("title", "私人标题 13800000000");
        input.put("description", "灯管没在闪，开关松动，电话13800000000");
        input.put("locationText", "305 门口 13800000000");
        var created = body(write(TICKETS, "alice", input).andExpect(status().isCreated()));
        var id = UUID.fromString(created.get("id").stringValue());
        when(assistant.suggest(any())).thenReturn(new ReportAssistant.Suggestion(true, null, null,
                List.of(new ReportAssistant.Match(id, "同一处故障")), true));
        var list = body(mvc.perform(get(SUMMARIES).with(user(principal("bob")))).andExpect(status().isOk()));
        var detail = body(mvc.perform(get(SUMMARIES + "/{id}", id).with(user(principal("bob"))))
                .andExpect(status().isOk()));
        var suggestion = body(assist().andExpect(status().isOk()));
        assertThat(List.of(list.at("/items/0"), detail, suggestion.at("/matches/0/ticket")))
                .allSatisfy(summary -> {
                    assertSummary(summary);
                    assertThat(summary.get("title").stringValue()).isEqualTo(input.get("title"));
                    assertThat(summary.get("description").stringValue()).isEqualTo(input.get("description"));
                    assertThat(summary.get("locationText").stringValue()).isEqualTo(input.get("locationText"));
                });
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 20})
    void loadsMatchSummariesAndViewerFollowsInOneQuery(int count) throws Exception {
        var hits = new ArrayList<ReportAssistant.Match>();
        for (int i = 0; i < count; i++) {
            var id = submit(HALL);
            jdbc.update("insert into fixhere.ticket_follow(account_id,ticket_id) values (?,?)",
                    account(i % 2 == 0 ? "bob" : "alice"), id);
            hits.add(new ReportAssistant.Match(id, "同一处故障"));
        }
        when(assistant.suggest(any())).thenReturn(new ReportAssistant.Suggestion(true, null, null, hits, true));
        clearInvocations(queries);
        var items = body(assist().andExpect(status().isOk())).get("matches");
        assertThat(items.size()).isEqualTo(count);
        for (int i = 0; i < count; i++) {
            var item = items.get(i).get("ticket");
            assertSummary(item);
            assertThat(item.get("id").stringValue()).isEqualTo(hits.get(i).ticketId().toString());
            assertThat(item.get("following").asBoolean()).isEqualTo(i % 2 == 0);
        }
        verify(queries, times(count == 0 ? 0 : 1)).sql(contains("fixhere.ticket_follow"));
    }

    @Test
    void assistanceUsesFullCurrentDescriptionsOnlyInTheSelectedOpenArea() throws Exception {
        var open = submit(HALL);
        var closed = submit(HALL);
        var elsewhere = submit(LIBRARY);
        jdbc.update("update fixhere.ticket set status = 'CLOSED', assignee_id = ? where id = ?", account("tech"), closed);
        entities.clear();
        when(assistant.suggest(any())).thenReturn(new ReportAssistant.Suggestion(true, null, null, List.of(
                new ReportAssistant.Match(open, "同一盏灯"), new ReportAssistant.Match(elsewhere, "无关"),
                new ReportAssistant.Match(closed, "已关闭")), true));
        var response = body(assist().andExpect(status().isOk()).andExpect(jsonPath("$.matches.length()").value(1))
                .andExpect(jsonPath("$.matches[0].ticket.id").value(open.toString())));
        assertSummary(response.at("/matches/0/ticket"));
        var request = ArgumentCaptor.forClass(ReportAssistant.Input.class);
        verify(assistant).suggest(request.capture());
        assertThat(request.getValue().candidates()).singleElement().satisfies(candidate -> {
            assertThat(candidate.id()).isEqualTo(open);
            assertThat(candidate.description()).isEqualTo(LIGHT.name() + " " + DESCRIPTION).doesNotContain(ORIGINAL);
            assertThat(candidate.locationText()).isEqualTo(form(HALL).get("locationText"));
        });
    }

    @Test
    void omitsTicketsClosedDuringInferenceWithoutDiscardingOtherMatches() throws Exception {
        var closed = submit(HALL);
        var stillOpen = submit(HALL);
        when(assistant.suggest(any())).thenAnswer(call -> {
            jdbc.update("update fixhere.ticket set status='CLOSED', assignee_id=? where id=?", account("tech"), closed);
            return new ReportAssistant.Suggestion(true, null, null, List.of(
                    new ReportAssistant.Match(closed, "已经关闭"), new ReportAssistant.Match(stillOpen, "仍待处理")), true);
        });
        assist().andExpect(status().isOk()).andExpect(jsonPath("$.matches.length()").value(1))
                .andExpect(jsonPath("$.matches[0].ticket.id").value(stillOpen.toString()));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void candidateLimitUsesExactLocationThenRecencyWithoutKeywordRanking(boolean exactLocation) throws Exception {
        var first = submit(HALL);
        if (exactLocation) jdbc.update("update fixhere.ticket set location_text = '305' where id = ?", first);
        jdbc.update("""
                insert into fixhere.ticket
                (id, reporter_id, area_id, category_id, title, original_description, description,
                 location_text, status, priority, version, created_at, updated_at)
                select gen_random_uuid(), reporter_id, area_id, category_id, title, '灯不亮', '灯不亮',
                    '大厅', status, priority, version, created_at + interval '1 minute', updated_at + interval '1 minute'
                from fixhere.ticket cross join generate_series(1, 21) where id = ?
                """, first);
        entities.clear();
        when(assistant.suggest(any())).thenReturn(new ReportAssistant.Suggestion(true, null, null, List.of(), true));
        assist().andExpect(status().isOk());
        var request = ArgumentCaptor.forClass(ReportAssistant.Input.class);
        verify(assistant).suggest(request.capture());
        assertThat(request.getValue().candidates()).hasSize(20);
        if (exactLocation) {
            assertThat(request.getValue().candidates().getFirst().id()).isEqualTo(first);
        } else {
            assertThat(request.getValue().candidates()).extracting(ReportAssistant.Candidate::id).doesNotContain(first);
        }
    }

    @Test
    void unavailableAssistantDoesNotWriteOrBlockManualSubmission() throws Exception {
        when(assistant.suggest(any())).thenReturn(new ReportAssistant.Suggestion(false, null, null, List.of(), false));
        assist().andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.matchingAvailable").value(false));
        var id = submit(HALL);
        mvc.perform(get(TICKETS + "/mine").with(user(principal("alice")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(id.toString()));
        mvc.perform(get(TICKETS + "/mine").with(user(principal("bob")))).andExpect(jsonPath("$.items").isEmpty());
        verify(assistant).suggest(any());
    }

    @Test
    void listsApplyScopeFiltersBusinessOrderAndStablePaging() throws Exception {
        var high = submit(HALL);
        var normal = submit(LIBRARY);
        var low = submit(HALL);
        jdbc.update("update fixhere.ticket set created_at = '2026-01-02 00:00:00+00' where reporter_id = ?", account("alice"));
        jdbc.update("update fixhere.ticket set priority = 'HIGH' where id = ?", high);
        jdbc.update("update fixhere.ticket set priority = 'LOW', created_at = '2026-01-03 00:00:00+00' where id = ?", low);
        write(TICKETS, "bob", form(HALL)).andExpect(status().isCreated());
        jdbc.update("update fixhere.ticket set created_at = '2026-01-04 00:00:00+00' where reporter_id = ?", account("bob"));
        entities.clear();
        mvc.perform(get(TICKETS + "/mine").with(user(principal("alice"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.items[0].id").value(high.toString()))
                .andExpect(jsonPath("$.items[1].id").value(normal.toString()))
                .andExpect(jsonPath("$.items[2].id").value(low.toString()));
        mvc.perform(get(TICKETS + "/mine").with(user(principal("alice"))).param("size", "1").param("page", "1")
                        .param("priority", "LOW,HIGH").param("status", "UNCLAIMED,CLOSED")
                        .param("areaId", HALL.id().toString()).param("categoryId", LIGHT.id().toString())
                        .param("sort", "priority,asc", "createdAt,desc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items[0].id").value(high.toString()));
        mvc.perform(get(SUMMARIES).with(user(principal("bob"))).param("areaId", HALL.id().toString())
                        .param("createdFrom", "2026-01-02T00:00:00Z").param("createdTo", "2026-01-03T00:00:00Z"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(high.toString()))
                .andExpect(jsonPath("$.items[0].title").value("私人标题"));
    }

    @Test
    void listsRejectInvalidRangesSortTermsAndScopeOverrides() throws Exception {
        var invalid = Map.of("size", "101", "page", "-1", "status", "NOT_FOUND", "priority", "TOP",
                "categoryId", "xyz", "areaId", "1-2-3-4-5", "createdTo", "yesterday",
                "sort", "title,asc", "reporterId", account("bob").toString());
        for (var filter : invalid.entrySet()) {
            mvc.perform(get(TICKETS + "/mine").with(user(principal("alice"))).param(filter.getKey(), filter.getValue()))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        mvc.perform(get(SUMMARIES).with(user(principal("alice"))).param("createdFrom", "2026-01-01T00:00:00Z")
                        .param("createdTo", "2026-01-01T00:00:00Z")).andExpect(status().isBadRequest());
        mvc.perform(get(SUMMARIES).with(user(principal("alice"))).param("following", "invalid"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(SUMMARIES).with(user(principal("alice"))).param("sort", "priority,desc", "updatedAt,other"))
                .andExpect(status().isBadRequest());
    }
}
