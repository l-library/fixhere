package com.fixhere.report;

import com.fixhere.report.ReportDirectory.Area;
import com.fixhere.report.ReportDirectory.Category;
import com.fixhere.report.ReportDirectory.Reporter;
import com.fixhere.report.ai.ReportAssistant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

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

    private static final String ROOT = "/api/v1/reports";
    private static final Area HALL = new Area(UUID.randomUUID(), "教学楼", "三层");
    private static final Area LIBRARY = new Area(UUID.randomUUID(), "图书馆", null);
    private static final Category LIGHT = new Category(UUID.randomUUID(), "照明");
    private static final UUID ALICE = UUID.randomUUID(), BOB = UUID.randomUUID();
    private static final String DESCRIPTION = "灯闪烁，工号1234，请联系 alice@example.invalid";

    @TestConfiguration(proxyBeanMethods = false)
    static class DirectoryConfig {
        @Bean
        ReportDirectory directory() {
            return session -> switch (session.getName()) {
                case "alice", "bob" -> Optional.of(new Reporter(session.getName().equals("alice") ? ALICE : BOB,
                        List.of(HALL, LIBRARY), List.of(LIGHT)));
                case "unconfigured" -> Optional.of(new Reporter(UUID.randomUUID(), List.of(), List.of()));
                default -> Optional.empty();
            };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @MockitoBean ReportAssistant assistant;

    private byte[] form(Area area, UUID category, String location) {
        return mapper.writeValueAsBytes(new ReportDtos.Submission(area.id(), category, "私人标题", DESCRIPTION, location));
    }

    private UUID submit(Area area) throws Exception {
        var session = new MockHttpSession();
        var tokenResponse = mvc.perform(get(ROOT + "/csrf").session(session).with(user("alice")))
                .andExpect(status().isOk()).andReturn().getResponse();
        var token = mapper.readValue(tokenResponse.getContentAsByteArray(), ReportDtos.Csrf.class);
        var response = mvc.perform(post(ROOT).session(session).header(token.headerName(), token.token())
                        .contentType(APPLICATION_JSON).content(form(area, LIGHT.id(), "305 门口，找小李")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("UNCLAIMED"))
                .andExpect(jsonPath("$.originalDescription").value(DESCRIPTION)).andReturn().getResponse();
        return mapper.readValue(response.getContentAsByteArray(), ReportDtos.OwnTicket.class).id();
    }

    @Test
    void checksSessionCsrfDirectoryAndFieldsBeforeSaving() throws Exception {
        mvc.perform(get(ROOT + "/options")).andExpect(status().isUnauthorized());
        mvc.perform(get(ROOT + "/options").with(user("unconfigured")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.areas").isEmpty());
        var valid = form(HALL, LIGHT.id(), "305");
        mvc.perform(get(ROOT + "/mine").param("size", "101").with(user("alice")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("size"));
        mvc.perform(get(ROOT + "/following").param("page", "-1").with(user("bob")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("page"));
        mvc.perform(post(ROOT).with(user("alice")).contentType(APPLICATION_JSON).content(valid))
                .andExpect(status().isForbidden());
        mvc.perform(post(ROOT).with(user("disabled")).with(csrf()).contentType(APPLICATION_JSON).content(valid))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(post(ROOT).with(user("unconfigured")).with(csrf()).contentType(APPLICATION_JSON).content(valid))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("areaId"));
        for (var invalid : List.of(form(HALL, UUID.randomUUID(), "305"), form(HALL, LIGHT.id(), "  "))) {
            mvc.perform(post(ROOT).with(user("alice")).with(csrf()).contentType(APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        assertThat(jdbc.queryForObject("select count(*) from fixhere.ticket", Integer.class)).isZero();
    }

    @Test
    void submissionAndCommentsStayPrivateEvenAfterFollowingTwice() throws Exception {
        var id = submit(HALL);
        assertThat(jdbc.queryForList("""
                select operator_id from fixhere.ticket_event where ticket_id = ? and event_type = 'SUBMITTED'
                """, UUID.class, id)).containsExactly(ALICE);
        var comment = "{\"text\":\"修好了\"}";
        mvc.perform(post(ROOT + "/mine/{id}/comments", id).with(user("alice")).with(csrf())
                        .contentType(APPLICATION_JSON).content(comment))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.mine").value(true));
        for (int i = 0; i < 2; i++) {
            mvc.perform(put(ROOT + "/following/{id}", id).with(user("bob")).with(csrf()))
                    .andExpect(status().isNoContent());
        }
        var follows = mvc.perform(get(ROOT + "/following").with(user("bob")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(id.toString())).andReturn().getResponse();
        assertThat(mapper.readTree(follows.getContentAsByteArray()).at("/items/0").propertyNames())
                .containsExactlyInAnyOrder("id", "areaName", "categoryName", "status", "createdAt");
        mvc.perform(get(ROOT + "/mine").with(user("bob"))).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(ROOT + "/mine/{id}", id).with(user("bob"))).andExpect(status().isNotFound());
        mvc.perform(post(ROOT + "/mine/{id}/comments", id).with(user("bob")).with(csrf())
                        .contentType(APPLICATION_JSON).content(comment)).andExpect(status().isNotFound());
        mvc.perform(get(ROOT + "/mine/{id}", id).with(user("alice"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.ticket.status").value("UNCLAIMED"))
                .andExpect(jsonPath("$.comments.length()").value(1))
                .andExpect(jsonPath("$.comments[0].text").value("修好了"));
        verifyNoInteractions(assistant);
    }

    @Test
    void assistanceOnlyUsesRedactedOpenCandidatesInTheSelectedArea() throws Exception {
        var open = submit(HALL);
        var closed = submit(HALL);
        var elsewhere = submit(LIBRARY);
        jdbc.update("update fixhere.ticket set status = 'CLOSED' where id = ?", closed);
        when(assistant.suggest(any())).thenReturn(new ReportAssistant.Suggestion(true, null, null, List.of(
                new ReportAssistant.Match(open, "同一盏灯"), new ReportAssistant.Match(elsewhere, "无关")), true));
        var input = new ReportDtos.AssistanceRequest(HALL.id(), "灯不亮", "305");
        mvc.perform(post(ROOT + "/assistance").with(user("bob")).with(csrf())
                        .contentType(APPLICATION_JSON).content(mapper.writeValueAsBytes(input)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.matches.length()").value(1))
                .andExpect(jsonPath("$.matches[0].ticket.id").value(open.toString()))
                .andExpect(jsonPath("$.matches[0].ticket.originalDescription").doesNotExist());
        var request = ArgumentCaptor.forClass(ReportAssistant.Input.class);
        verify(assistant).suggest(request.capture());
        assertThat(request.getValue().candidates()).singleElement().satisfies(candidate -> {
            assertThat(candidate.id()).isEqualTo(open);
            assertThat(candidate.description()).contains("灯").doesNotContain("alice", "@");
            assertThat(candidate.locationText()).contains("305").doesNotContain("小李", "1234");
        });
    }

    @Test
    void relevantOldReportIsRankedBeforeTheModelInputIsLimited() throws Exception {
        var first = submit(HALL);
        jdbc.update("""
                insert into fixhere.ticket
                (id, reporter_id, area_id, area_name, category_id, category_name, title,
                    original_description, location_text, status, created_at)
                select gen_random_uuid(), reporter_id, area_id, area_name, category_id, category_name, title,
                    '灯不亮', '大厅', status, created_at + interval '1 minute'
                from fixhere.ticket cross join generate_series(1, 21) where id = ?
                """, first);
        when(assistant.suggest(any())).thenReturn(new ReportAssistant.Suggestion(true, null, null, List.of(), true));
        var input = new ReportDtos.AssistanceRequest(HALL.id(), "灯闪烁", "305");
        mvc.perform(post(ROOT + "/assistance").with(user("bob")).with(csrf())
                        .contentType(APPLICATION_JSON).content(mapper.writeValueAsBytes(input)))
                .andExpect(status().isOk());
        var request = ArgumentCaptor.forClass(ReportAssistant.Input.class);
        verify(assistant).suggest(request.capture());
        assertThat(request.getValue().candidates()).hasSize(20);
        assertThat(request.getValue().candidates().getFirst().id()).isEqualTo(first);
    }

    @Test
    void unavailableAssistantDoesNotWriteOrBlockManualSubmission() throws Exception {
        when(assistant.suggest(any())).thenReturn(new ReportAssistant.Suggestion(false, null, null, List.of(), false));
        var input = new ReportDtos.AssistanceRequest(HALL.id(), DESCRIPTION, "305 门口，找小李");
        mvc.perform(post(ROOT + "/assistance").with(user("alice")).with(csrf())
                        .contentType(APPLICATION_JSON).content(mapper.writeValueAsBytes(input)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));
        var id = submit(HALL);
        mvc.perform(get(ROOT + "/mine").with(user("alice"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(id.toString()));
        verify(assistant).suggest(any());
    }
}
