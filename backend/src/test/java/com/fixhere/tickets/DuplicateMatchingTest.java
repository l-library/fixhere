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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

/** Replay incorrect provider decisions through the same entry points as AC-08 and the report form. */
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
    @CsvSource(delimiter = '|', value = {
            "水龙头关紧后还在滴水。|一楼东门洗手池从左数第三个|水龙头关紧后还在滴水。|一楼东门洗手池从左数第二个",
            "第一张桌子的抽屉掉了。|四楼408教室第一排靠窗|这排靠窗的桌子抽屉脱落了。|四楼408教室最后一排靠窗",
            "夜里这盏路灯不亮。|西门外路灯杆07号|晚上路灯不亮，旁边几盏正常。|西门外路灯杆08号",
            "龙头关了还漏水。|一楼靠南门的洗手池|水龙头没有漏，漏水的是下面的水管。|一楼靠南门的洗手池"
    })
    void conflictingEvidenceRejectsProviderHit(String fault, String place, String oldFault, String oldPlace) {
        var result = assistant().matchOnly(fault, place, candidate(oldFault, oldPlace));
        assertThat(result.available()).isTrue();
        assertThat(result.matches()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    void stuckWaterOutletIsSuggestedOnceOnlyAfterValidResponse(Reply mode) {
        reply = mode;
        var existing = candidate("左边开关卡死，接不到水。", "一楼西门外饮水台左侧");
        var result = assistant().matchOnly("饮水台左边的水龙头拧不动，出不了水。", "一楼西门外饮水处", existing);
        if (mode == Reply.INVALID || mode == Reply.TIMEOUT) {
            assertThat(result.failureCode()).isEqualTo(mode == Reply.TIMEOUT ? "TIMEOUT" : "INVALID_RESPONSE");
            assertThat(result.matches()).isEmpty();
        } else {
            assertThat(result.available()).isTrue();
            assertThat(result.matches()).extracting(Match::ticketId).containsExactly(existing.id());
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "从前数|从后数|从后数第3排",
            "从北往南数|从南往北数|从南数第3排"
    })
    void keepsReverseRowMatchesAndRejectsOnlyConflictsFromTheSameOrigin(
            String forward, String backward, String expectedHint) {
        var reverse = candidate("靠窗座椅松动", backward + "第三排靠窗座椅");
        var different = candidate("靠窗座椅松动", forward + "第三排靠窗座椅");
        var result = assistant().suggest(new ReportAssistant.Input("靠窗座椅松动", forward + "第二排靠窗座椅",
                "教学楼", "", List.of(), List.of(reverse, different)));
        assertThat(result.matchingAvailable()).isTrue();
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(reverse.id());
        assertThat(requests).anySatisfy(data -> assertThat(mapper.readTree(data)
                .at("/candidates/0/locationText").asString()).contains(expectedHint).doesNotContain("靠窗座椅"));
    }

    @Test
    void unknownRowOriginNeitherVetoesTheMatchNorLeaksTheLandmark() {
        var existing = candidate("靠窗座椅松动", "从讲台数第三排靠窗座椅");
        var result = assistant().matchOnly("靠窗座椅松动", "第二排靠窗座椅", existing);
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(existing.id());
        assertThat(requests).singleElement().satisfies(data ->
                assertThat(data).doesNotContain("讲台", "第三排", "第3排"));
    }

    @Test
    void doesNotChooseBetweenSeveralPlausibleOutletsOrExposeRawDescriptions() {
        reply = Reply.NONE;
        var first = candidate("左边开关卡死，接不到水。补充甲", "一楼西门外饮水台左侧");
        var second = candidate("左侧的龙头转不动，无法出水。补充乙", "一楼西门外饮水处");
        var result = assistant().suggest(new ReportAssistant.Input("左边龙头拧不动，出不了水", "一楼西门外饮水台",
                "体育馆", "", List.of(), List.of(first, second)));
        assertThat(result.matchingAvailable()).isTrue();
        assertThat(result.matches()).isEmpty();
        assertThat(requests).anySatisfy(data -> {
            var fields = mapper.readTree(data).at("/candidates/0");
            assertThat(fields.path("description").asString()).contains("开关", "无法出水").doesNotContain("门");
            assertThat(fields.path("locationText").asString()).contains("左侧");
            assertThat(data).doesNotContain("补充甲", "补充乙");
        });
    }

    @Test
    void suggestionsKeepTheRightCandidateAndDoNotForwardPrivateDetails() {
        var other = candidate("路灯不亮。", "西门外路灯杆08号");
        var same = candidate("路灯不亮。值班记录甲，联系人小陈，电话13800001234", "西门外路灯杆07号，工号9876");
        var result = assistant().suggest(new ReportAssistant.Input("夜里这盏路灯不亮。", "西门外路灯杆07号",
                "操场", "", List.of(), List.of(other, same)));
        assertThat(result.matchingAvailable()).isTrue();
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(same.id());
        assertThat(requests).hasSize(2).allSatisfy(body -> assertThat(body)
                .doesNotContain("值班记录甲", "小陈", "13800001234", "9876", same.id().toString(), other.id().toString()));
    }
}
