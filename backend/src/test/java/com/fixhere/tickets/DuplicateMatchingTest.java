package com.fixhere.tickets;

import com.fixhere.ai.ReportAssistant;
import com.fixhere.ai.ReportAssistant.Candidate;
import com.fixhere.ai.ReportAssistant.Match;
import com.fixhere.config.AiProperties;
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
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

/** Check model selection, full candidate text and the same failure handling as the form. */
class DuplicateMatchingTest {
    private enum Reply { ALL, NONE, INVALID, TIMEOUT }
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ConcurrentLinkedQueue<String> requests = new ConcurrentLinkedQueue<>();
    private final CountDownLatch release = new CountDownLatch(1);
    private HttpServer server;
    private volatile Reply reply = Reply.ALL;

    @BeforeEach
    void startProvider() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                String body = mapper.readTree(exchange.getRequestBody()).at("/messages/1/content").stringValue();
                requests.add(body);
                var request = mapper.readTree(body);
                String content = "{\"draft\":null,\"locationHint\":null}";
                if (request.has("candidates")) {
                    if (reply == Reply.TIMEOUT) {
                        try {
                            release.await(3, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        return;
                    }
                    int count = reply == Reply.ALL ? request.path("candidates").size() : 0;
                    var hits = IntStream.range(0, count)
                            .mapToObj(i -> Map.of("candidate", i, "reason", "SAME_FIXTURE")).toList();
                    content = reply == Reply.INVALID ? "{}" : mapper.writeValueAsString(Map.of("matches", hits));
                }
                byte[] response = mapper.writeValueAsBytes(Map.of("choices", List.of(
                        Map.of("message", Map.of("content", content), "finish_reason", "stop"))));
                exchange.sendResponseHeaders(200, response.length);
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

    private ReportAssistant assistant() {
        var base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        var timeout = reply == Reply.TIMEOUT ? Duration.ofMillis(200) : Duration.ofSeconds(2);
        return new ReportAssistant(new AiProperties(base, "local-test", "local-key", timeout), mapper);
    }

    private Candidate candidate(String description, String location) {
        return ReportSuggestions.candidate(UUID.randomUUID(), "", description, location);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    void onlyShowsWhatTheProviderSelected(Reply mode) {
        reply = mode;
        var existing = candidate("左边开关卡死，接不到水。", "一楼西门外饮水台左侧");
        var result = assistant().matchOnly("饮水台左边的水龙头拧不动，出不了水。", "一楼西门外饮水处", existing);
        switch (mode) {
            case ALL -> assertThat(result.matches()).extracting(Match::ticketId).containsExactly(existing.id());
            case NONE -> assertThat(result.available()).isTrue();
            case INVALID -> assertThat(result.failureCode()).isEqualTo("INVALID_RESPONSE");
            case TIMEOUT -> assertThat(result.failureCode()).isEqualTo("TIMEOUT");
        }
        if (mode != Reply.ALL) assertThat(result.matches()).isEmpty();
        assertThat(requests).hasSize(1);
    }

    @Test
    void preservesCategoryAndFullCandidateTextWithoutForwardingIds() {
        var existing = ReportSuggestions.candidate(UUID.randomUUID(), "展陈设备",
                "悬挂装置失灵，取件码1234，联系小陈", "北侧展厅，工号9876");
        var result = assistant().matchOnly("展示装置不动了", "北侧", existing);
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(existing.id());
        assertThat(requests).singleElement().satisfies(body -> assertThat(body)
                .contains("展陈设备 悬挂装置失灵，取件码1234，联系小陈", "北侧展厅，工号9876")
                .doesNotContain("comparison", existing.id().toString()));
    }

    @Test
    void doesNotChooseBetweenSeveralPlausibleOutletsAndPreservesTheirDescriptions() {
        reply = Reply.NONE;
        var first = candidate("左边开关卡死，接不到水。补充甲", "一楼西门外饮水台左侧");
        var second = candidate("左侧的龙头转不动，无法出水。补充乙", "一楼西门外饮水处");
        var result = assistant().suggest(new ReportAssistant.Input("左边龙头拧不动，出不了水", "一楼西门外饮水台",
                "体育馆", "", List.of(), List.of(first, second)));
        assertThat(result.matchingAvailable()).isTrue();
        assertThat(result.matches()).isEmpty();
        assertThat(requests).anySatisfy(data -> {
            var fields = mapper.readTree(data).at("/candidates/0");
            assertThat(fields.path("description").asString()).isEqualTo(first.description());
            assertThat(fields.path("locationText").asString()).isEqualTo(first.locationText());
            assertThat(mapper.readTree(data).at("/candidates/1/description").asString()).isEqualTo(second.description());
        });
    }

    @Test
    void retainsBothModelSuggestionsAndDistinctFixtureNumbersForHumanReview() {
        var other = candidate("路灯不亮。", "西门外路灯杆08号");
        var same = candidate("路灯不亮。值班记录甲，联系人小陈，电话13800001234", "西门外路灯杆07号，工号9876");
        var result = assistant().suggest(new ReportAssistant.Input("夜里这盏路灯不亮。", "西门外路灯杆07号",
                "操场", "", List.of(), List.of(other, same)));
        assertThat(result.matchingAvailable()).isTrue();
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(other.id(), same.id());
        assertThat(requests).hasSize(2).allSatisfy(body -> assertThat(body)
                .doesNotContain(same.id().toString(), other.id().toString()));
        assertThat(requests).filteredOn(body -> mapper.readTree(body).has("candidates")).singleElement().satisfies(body -> {
            var candidates = mapper.readTree(body).get("candidates");
            assertThat(candidates.get(0).get("locationText").asString()).isEqualTo("西门外路灯杆08号");
            assertThat(candidates.get(1).get("description").asString()).isEqualTo(same.description());
            assertThat(candidates.get(1).get("locationText").asString()).isEqualTo(same.locationText());
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"灯坏了", "灯没坏", "窗户无法关闭", "坐板往上翘",
            "灯管路灯照明水龙头龙头饮水台饮水处开关洗手池水管管道马桶门锁漏水"})
    void preservesCandidateSemanticsWithoutVocabularyOrTokenLimits(String description) {
        var existing = candidate(description, "教学楼305室，一楼东南侧");
        assertThat(existing.description()).isEqualTo(description);
        var result = assistant().matchOnly("检查设施", "教学楼305室", existing);
        assertThat(result.matches()).hasSize(1);
        assertThat(requests).singleElement().satisfies(body -> {
            var fields = mapper.readTree(body).at("/candidates/0");
            assertThat(fields.get("description").asString()).isEqualTo(description);
            assertThat(fields.get("locationText").asString()).isEqualTo(existing.locationText());
        });
    }
}
