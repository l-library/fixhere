package com.fixhere.ai;

import com.fixhere.config.AiProperties;
import com.fixhere.ai.ReportAssistant.*;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

class ReportAssistantTest {
    private static final Option CATEGORY = new Option(UUID.randomUUID(), "给排水");
    private static final Candidate CANDIDATE = new Candidate(UUID.randomUUID(), "水管漏水", "东侧");
    private static final String DESCRIPTION = "持续漏水，请检查水管接口。";
    private static final String DRAFT = """
            {"draft":{"title":"水管漏水","description":"持续漏水，请检查水管接口。","category":0,"locationText":"511教室"},"locationHint":"511教室"}
            """;
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ConcurrentLinkedQueue<String> requests = new ConcurrentLinkedQueue<>();
    private final CountDownLatch release = new CountDownLatch(1);
    private HttpServer server;
    private String draft = DRAFT;
    private String matches = """
            {"matches":[{"candidate":0,"reason":"SAME_FIXTURE"}]}
            """;
    private int status = 200;
    private boolean stall;

    @BeforeEach
    void startProvider() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                if (!"Bearer test-key".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                    exchange.sendResponseHeaders(401, -1);
                    return;
                }
                var payload = mapper.readTree(exchange.getRequestBody());
                if (!"POST".equals(exchange.getRequestMethod()) || !payload.path("stream").isBoolean()
                        || payload.path("stream").asBoolean() || !"DeepSeek-V4.1-Flash".equals(payload.path("model").asString())
                        || !"json_object".equals(payload.at("/response_format/type").asString())) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                String data = payload.at("/messages/1/content").stringValue();
                requests.add(data);
                String content = mapper.readTree(data).has("candidates") ? matches : draft;
                byte[] response = mapper.writeValueAsBytes(Map.of("choices", List.of(
                        Map.of("message", Map.of("content", content, "reasoning", "not a user-facing answer",
                                "reasoning_content", "ignore this too"), "finish_reason", "stop"))));
                exchange.sendResponseHeaders(status, response.length);
                if (stall) {
                    try {
                        release.await(3, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
    }

    @AfterEach
    void stopProvider() {
        release.countDown();
        server.stop(0);
    }

    private ReportAssistant assistant(String key, Duration timeout) {
        var base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/");
        return new ReportAssistant(new AiProperties(base, "DeepSeek-V4.1-Flash", key, timeout), mapper);
    }

    private Suggestion suggest(String background, Candidate... candidates) {
        return assistant("test-key", Duration.ofSeconds(2)).suggest(input(background, candidates));
    }

    private Input input(String background, Candidate... candidates) {
        return new Input("511教室漏水，联系人张三，１３８-００００-００００，student@example.test", "东侧",
                "图书馆", background, List.of(CATEGORY), List.of(candidates));
    }

    @Test
    void matchOnlySendsOneSanitizedRequestAndKeepsUnavailableDistinctFromNoHits() {
        var assistant = assistant("test-key", Duration.ofSeconds(2));
        matches = "{\"matches\":[]}";
        var result = assistant.matchOnly("联系人张三，水管漏水", "511教室", CANDIDATE);
        assertThat(result.available()).isTrue();
        assertThat(result.matches()).isEmpty();
        assertThat(requests).singleElement().satisfies(body -> assertThat(body)
                .contains("candidates", "水管漏水", "511教室").doesNotContain("张三", "categories", "test-key"));

        matches = "{\"matches\":[{\"candidate\":1,\"reason\":\"SAME_FIXTURE\"}]}";
        var invalid = assistant.matchOnly("水管漏水", "511教室", CANDIDATE);
        assertThat(invalid.available()).isFalse();
        assertThat(invalid.failureCode()).isEqualTo("INVALID_RESPONSE");
        assertThat(requests).hasSize(2);
    }

    @Test
    void mapsOnlyServerSelectedIdsAndSeparatesDraftFromDuplicateEvidence() {
        var sensitive = new Candidate(UUID.randomUUID(), "学号12345678", "北门");
        var result = suggest("只有四层，电话0755-12345678", sensitive, CANDIDATE);
        assertThat(result.available()).isTrue();
        assertThat(result.matchingAvailable()).isTrue();
        assertThat(result.draft()).isEqualTo(new Draft("水管漏水", CATEGORY.id(), "511教室", DESCRIPTION));
        assertThat(result.locationHint()).contains("511教室", "请核对");
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(CANDIDATE.id());
        assertThat(requests).hasSize(2).allSatisfy(request -> assertThat(request)
                .doesNotContain("张三", "138", "student@", "12345678", "北门", "test-key",
                        CATEGORY.id().toString(), CANDIDATE.id().toString()));
        assertThat(requests).anySatisfy(request -> assertThat(request).contains("只有四层").doesNotContain("水管漏水"));
        assertThat(requests).anySatisfy(request -> assertThat(request).contains("水管漏水").doesNotContain("只有四层"));
    }

    @Test
    void redactsLabeledContactsAndShortIdsInBothProviderRequestsWithoutErasingRooms() {
        String description = "305 门口，找小李，找张同学，工号1234，学号５６７８，微\u200b信: luo_x，值班员王明，name: TestName";
        var input = new Input(description, "东侧，刘师傅，@repair_user", "教学楼", "一楼，负责人赵六",
                List.of(CATEGORY), List.of(CANDIDATE, new Candidate(UUID.randomUUID(), "找小陈", "西门")));
        assistant("test-key", Duration.ofSeconds(2)).suggest(input);
        assertThat(requests).hasSize(2).allSatisfy(request -> assertThat(request)
                .contains("305 门口", "东侧")
                .doesNotContain("小李", "张同学", "1234", "5678", "luo_x", "王明", "TestName",
                        "刘师傅", "repair_user", "赵六", "小陈", "西门"));
        assertThat(ReportAssistant.redact("305门口，工号1234，找小李")).contains("305门口").doesNotContain("1234", "小李");
    }

    @Test
    void onlyFlagsAUserProvidedLocationWhenBackgroundExists() {
        assertThat(suggest("").locationHint()).isNull();
        draft = DRAFT.replace("511教室", "另一间教室");
        var result = suggest("只有四层");
        assertThat(result.locationHint()).isNull();
        assertThat(result.draft().locationText()).isEmpty();
    }

    @Test
    void enforcesTicketTextLimitsAndKeepsMatchingAvailableWhenDraftIsTooLong() {
        var title = "灯".repeat(100);
        var location = "走廊".repeat(150);
        var request = new Input("灯闪烁", location, "教学楼", null, List.of(CATEGORY), List.of(CANDIDATE));
        var assistant = assistant("test-key", Duration.ofSeconds(2));
        var boundary = DRAFT.replace("水管漏水", title).replace("\"locationText\":\"511教室\"",
                "\"locationText\":\"" + location + "\"");
        draft = boundary;
        assertThat(assistant.suggest(request).draft()).isEqualTo(new Draft(title, CATEGORY.id(), location, DESCRIPTION));
        for (String oversized : List.of(boundary.replace(title, title + "灯"), boundary.replace(location, location + "口"),
                boundary.replace(DESCRIPTION, "灯".repeat(5001)))) {
            draft = oversized;
            var result = assistant.suggest(request);
            assertThat(result.draft()).isNull();
            assertThat(result.matchingAvailable()).isTrue();
            assertThat(result.matches()).hasSize(1);
        }
    }

    @Test
    void rejectsMissingBlankOversizedOrUnsafeDescriptions() {
        var assistant = assistant("test-key", Duration.ofSeconds(2));
        var request = input("", CANDIDATE);
        for (String invalid : List.of(
                DRAFT.replace("\"description\":\"" + DESCRIPTION + "\",", ""),
                DRAFT.replace(DESCRIPTION, "  "),
                DRAFT.replace(DESCRIPTION, "灯".repeat(5001)),
                DRAFT.replace(DESCRIPTION, "联系人张三"),
                DRAFT.replace(DESCRIPTION, "漏水[已隐去]"),
                DRAFT.replace("\"description\":\"" + DESCRIPTION + "\"", "\"description\":null"))) {
            draft = invalid;
            var result = assistant.suggest(request);
            assertThat(result.draft()).isNull();
            assertThat(result.matchingAvailable()).isTrue();
            assertThat(result.matches()).hasSize(1);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "1", "0.0", "\"0\"", "true"})
    void rejectsInvalidCategoryReferences(String category) {
        draft = DRAFT.replace("\"category\":0", "\"category\":" + category);
        assertThat(suggest(null)).isEqualTo(new Suggestion(false, null, null, List.of(), true));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"matches\":[{\"candidate\":1,\"reason\":\"SAME_FIXTURE\"}]}",
            "{\"matches\":[{\"candidate\":0,\"reason\":\"报修人姓名\"}]}", "not json"})
    void failedDuplicateCheckDoesNotHideUsableDraft(String invalid) {
        matches = invalid;
        var result = suggest("", CANDIDATE);
        assertThat(result.available()).isTrue();
        assertThat(result.matchingAvailable()).isFalse();
        assertThat(result.draft()).isNotNull();
        assertThat(result.matches()).isEmpty();
    }

    @Test
    void failedDraftDoesNotHideUsableMatches() {
        draft = "invalid";
        var result = suggest("", CANDIDATE);
        assertThat(result.available()).isTrue();
        assertThat(result.matchingAvailable()).isTrue();
        assertThat(result.draft()).isNull();
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(CANDIDATE.id());
    }

    @Test
    void distinguishesNoCandidatesAndNoHitsFromTwoFailedCalls() {
        var noCandidates = suggest("");
        assertThat(noCandidates.matchingAvailable()).isTrue();
        assertThat(noCandidates.matches()).isEmpty();
        assertThat(requests).hasSize(1);

        matches = "{\"matches\":[]}";
        var noHits = suggest("", CANDIDATE);
        assertThat(noHits.matchingAvailable()).isTrue();
        assertThat(noHits.matches()).isEmpty();

        status = 429;
        assertThat(suggest("", CANDIDATE)).isEqualTo(new Suggestion(false, null, null, List.of(), false));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void diagnosticsIdentifyRejectedAndInvalidRepliesWithoutPrintingSecrets(CapturedOutput output) {
        status = 403;
        draft = "provider-private-test-payload";
        assertThat(suggest("", CANDIDATE).available()).isFalse();
        assertThat(output.getAll()).contains("Report AI draft failed: HTTP_403",
                "Report AI matching failed: HTTP_403");

        status = 200;
        var partial = suggest("", CANDIDATE);
        assertThat(partial.draft()).isNull();
        assertThat(partial.matchingAvailable()).isTrue();
        assertThat(output.getAll()).contains("Report AI draft failed: INVALID_RESPONSE")
                .doesNotContain("provider-private-test-payload", "511教室", "联系人", "test-key",
                        "Bearer ", "你是校园报修助手", "SAME_FIXTURE");
    }

    @Test
    void incompleteSettingsDisableBothRequests() {
        var timeout = Duration.ofSeconds(1);
        var base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/");
        for (var settings : List.of(new AiProperties(null, "DeepSeek-V4.1-Flash", "test-key", timeout),
                new AiProperties(base, " ", "test-key", timeout),
                new AiProperties(base, "DeepSeek-V4.1-Flash", " ", timeout))) {
            assertThat(new ReportAssistant(settings, mapper).suggest(input("", CANDIDATE)))
                    .isEqualTo(new Suggestion(false, null, null, List.of(), false));
        }
        assertThat(requests).isEmpty();
    }

    @Test
    void rejectsMalformedTrailingAndOversizedRepliesAndRateLimits() {
        for (String invalid : List.of("invalid", DRAFT + "{}", "a".repeat(70000))) {
            draft = invalid;
            assertThat(suggest("").available()).isFalse();
        }
        status = 429;
        draft = DRAFT;
        assertThat(suggest("").available()).isFalse();
    }

    @Test
    void uncertaintyNeverInventsAnOptionOrAPlace() {
        draft = DRAFT.replace("\"category\":0", "\"category\":null").replace("511教室", "");
        assertThat(suggest("").draft()).isEqualTo(new Draft("水管漏水", null, "", DESCRIPTION));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void timeoutCoversStalledResponseBody(CapturedOutput output) {
        stall = true;
        var assistant = assistant("test-key", Duration.ofMillis(150));
        assertThat(assistant.suggest(input("")).available()).isFalse();
        assertThat(output.getAll()).contains("Report AI draft failed: TIMEOUT");
    }
}
