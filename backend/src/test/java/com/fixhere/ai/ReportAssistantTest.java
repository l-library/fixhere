package com.fixhere.ai;

import com.fixhere.config.AiProperties;
import com.fixhere.ai.ReportAssistant.*;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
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
    private final CountDownLatch bothStarted = new CountDownLatch(2);
    private final ExecutorService handlers = Executors.newVirtualThreadPerTaskExecutor();
    private HttpServer server;
    private String draft = DRAFT;
    private String matches = """
            {"matches":[{"candidate":0,"reason":"SAME_FIXTURE"}]}
            """;
    private int status = 200;
    private String finishReason = "stop";
    private boolean objectChoices;
    private boolean stall;
    private boolean stallDraft;
    private boolean stallMatching;
    private boolean stallHeaders;

    @BeforeEach
    void startProvider() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(handlers);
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
                boolean matching = mapper.readTree(data).has("candidates");
                if (stallDraft || stallMatching) {
                    bothStarted.countDown();
                    if (!await(bothStarted)) return;
                }
                String content = matching ? matches : draft;
                var choice = Map.of("message", Map.of("content", content, "reasoning", "not a user-facing answer",
                        "reasoning_content", "ignore this too"), "finish_reason", finishReason);
                byte[] response = mapper.writeValueAsBytes(Map.of("choices",
                        objectChoices ? Map.of("0", choice) : List.of(choice)));
                if (stallHeaders) await(release);
                exchange.sendResponseHeaders(status, response.length);
                if (stall || (matching ? stallMatching : stallDraft)) await(release);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
    }

    private static boolean await(CountDownLatch latch) {
        try {
            return latch.await(3, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @AfterEach
    void stopProvider() {
        release.countDown();
        server.stop(0);
        handlers.shutdownNow();
    }

    private ReportAssistant assistant(String key, Duration timeout) {
        var base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/");
        return new ReportAssistant(new AiProperties(base, "DeepSeek-V4.1-Flash", key, timeout), mapper);
    }

    private ReportAssistant completeAssistant() {
        var base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/");
        return new ReportAssistant(new AiProperties(base, "DeepSeek-V4.1-Flash", "test-key", Duration.ofSeconds(2)),
                mapper, true);
    }

    @Test
    void completeAnswerUsesSentOffsetsAndIgnoresAnswerOrder() {
        var hidden = new Candidate(UUID.randomUUID(), "联系李老师", "二楼");
        var second = new Candidate(new UUID(99, 4003), "水管渗水", "二楼");
        var different = new Candidate(new UUID(7, 101), "水管漏水", "三楼");
        matches = """
                {"decisions":[{"candidate":1,"decision":"SAME_FIXTURE"},
                              {"candidate":2,"decision":"SAME_FIXTURE"},
                              {"candidate":0,"decision":"SAME_LOCATION_AND_FAULT"}]}
                """;
        var result = completeAssistant().matchOnly("水管漏水", "二楼", CANDIDATE, hidden, second, different);
        assertThat(result.available()).isTrue();
        assertThat(result.trace().sent()).containsExactly(0, 2, 3);
        assertThat(result.trace().rejected()).containsExactly(2);
        assertThat(result.trace().decisions()).extracting(Decision::candidate).containsExactly(0, 1, 2);
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(CANDIDATE.id(), second.id());
        assertThat(requests).singleElement().satisfies(json -> {
            assertThat(json).doesNotContain("老师", second.id().toString(), "decision");
            var candidates = mapper.readTree(json).get("candidates");
            assertThat(candidates.size()).isEqualTo(3);
            for (int i = 0; i < 3; i++) assertThat(candidates.get(i).get("candidate").intValue()).isEqualTo(i);
        });
    }

    @Test
    void explicitDifferentBlocksSupplementButUnknownAllowsIndependentEvidence() {
        var item = new Candidate(UUID.randomUUID(), "坐板往上翘", "阶梯厅从后数第四排临走道");
        var assistant = completeAssistant();
        for (String decision : List.of("DIFFERENT", "UNKNOWN")) {
            matches = mapper.writeValueAsString(Map.of("decisions", List.of(Map.of("candidate", 0, "decision", decision))));
            var result = assistant.matchOnly("座椅翻板放下去自己弹回来。", "阶梯厅六排座位，第三排靠过道", item);
            assertThat(result.available()).isTrue();
            assertThat(result.trace().provider()).isEmpty();
            assertThat(result.trace().decisions()).containsExactly(new Decision(0, decision));
            if (decision.equals("UNKNOWN")) {
                assertThat(result.matches()).extracting(Match::ticketId).containsExactly(item.id());
                assertThat(result.trace().supplemented()).containsExactly(0);
            } else assertThat(result.matches()).isEmpty();
        }
    }

    @Test
    void oppositeExplicitOriginsRequireAnExactPhysicalConversionAndTheSameActiveFailure() {
        var actual = new Candidate(UUID.randomUUID(), "坐板往上翘", "露天厅从东往西第七排靠窗");
        var adjacent = new Candidate(UUID.randomUUID(), "坐板往上翘", "露天厅从东往西第六排靠窗");
        var other = new Candidate(UUID.randomUUID(), "椅背裂了", "露天厅从东往西第七排靠窗");
        matches = """
                {"decisions":[{"candidate":2,"decision":"DIFFERENT"},
                              {"candidate":1,"decision":"DIFFERENT"},
                              {"candidate":0,"decision":"DIFFERENT"}]}
                """;
        var assistant = completeAssistant();
        var result = assistant.matchOnly("座椅翻板放下去自己弹回来。", "露天厅共九排，从西往东第三排靠窗",
                actual, adjacent, other);
        assertThat(result.trace().provider()).isEmpty();
        assertThat(result.trace().supplemented()).containsExactly(0);
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(actual.id());
        assertThat(result.trace().decisions().getFirst().decision()).isEqualTo("DIFFERENT");
        for (String location : List.of("露天厅从西往东第三排靠窗", "露天厅共九排，从西往东第三排靠过道",
                "礼堂共九排，从西往东第三排靠窗", "露天厅共九排，可能从西往东第三排靠窗")) {
            assertThat(assistant.matchOnly("座椅翻板放下去自己弹回来。", location, actual, adjacent, other).matches())
                    .as(location).isEmpty();
        }
    }

    @Test
    void comparisonsDoNotDiscloseCandidateCodesLandmarksOrUseTheModelToOverruleDistinctTags() {
        var same = new Candidate(UUID.randomUUID(), "实验仪器 无法固定", "二楼",
                new DuplicateFeatures("固定不住", "二楼临星象展架，设备编号mx07"));
        var different = new Candidate(UUID.randomUUID(), "实验仪器 无法固定", "二楼",
                new DuplicateFeatures("固定不住", "二楼临甲乙丙展架，设备编号MX18"));
        matches = """
                {"decisions":[{"candidate":1,"decision":"SAME_FIXTURE"},
                              {"candidate":0,"decision":"SAME_FIXTURE"}]}
                """;
        var result = completeAssistant().matchOnly("夹不住", "二楼靠星象展架，设备编号MX7", same, different);
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(same.id());
        assertThat(result.trace().rejected()).containsExactly(1);
        var data = mapper.readTree(requests.element());
        assertThat(data.path("candidates").toString()).contains("标识一致", "标识不同", "地点用词重合")
                .doesNotContain("星象", "甲乙丙", "MX", "mx07", "18", same.id().toString());
    }

    @Test
    void unknownRequiresBothSpecificIdentityAndCorroboratedProcessButNeverOverridesAConflictingAnswer() {
        var assistant = completeAssistant();
        String text = "昨天晚上试了几次，今天早上还是启动三秒就停。";
        String location = "东区二楼星象演示厅，设备编号KT09";
        var actual = new Candidate(UUID.randomUUID(), "昨晚就发现运行五秒便停了，今早还不行。", "东区二层星象演示厅设备编号KT9");
        var wrongTag = new Candidate(UUID.randomUUID(), actual.description(), "东区二层星象演示厅设备编号KT8");
        var different = new Candidate(UUID.randomUUID(), "今早突然不能调节高度了。", actual.locationText());
        var unlocated = new Candidate(UUID.randomUUID(), actual.description(), "星象演示厅");
        var weak = new Candidate(UUID.randomUUID(), "运转几秒就停了。", actual.locationText());
        var resolved = new Candidate(UUID.randomUUID(), actual.description() + "现在修好了。", actual.locationText());
        var candidates = new Candidate[]{actual, wrongTag, different, unlocated, weak, resolved};
        for (String decision : List.of("UNKNOWN", "DIFFERENT")) {
            matches = mapper.writeValueAsString(Map.of("decisions", IntStream.range(0, candidates.length).mapToObj(
                    i -> new Decision(i, decision)).toList()));
            var result = assistant.matchOnly(text, location, candidates);
            assertThat(result.available()).isTrue();
            if ("UNKNOWN".equals(decision)) {
                assertThat(result.matches()).extracting(Match::ticketId).containsExactly(actual.id());
                assertThat(result.trace().supplemented()).containsExactly(0);
            } else assertThat(result.matches()).isEmpty();
        }
        matches = "{\"decisions\":[]}";
        assertThat(assistant.matchOnly(text, location, actual).matches()).isEmpty();
        assertThat(requests).hasSize(3);
    }

    @Test
    void combinesExplicitProcessAndLandmarkWithoutEquatingAnOlderRepairedIncident() {
        var assistant = completeAssistant();
        var after = new Candidate(UUID.randomUUID(), "今早到剩下三分钟时转轴完全不转。", "三层深空实验室，08号");
        var before = new Candidate(UUID.randomUUID(), "昨早剩下三分钟转轴完全不转。", after.locationText());
        var other = new Candidate(UUID.randomUUID(), after.description(), "三层流体实验室，08号");
        matches = """
                {"decisions":[{"candidate":0,"decision":"UNKNOWN"},{"candidate":1,"decision":"UNKNOWN"},
                              {"candidate":2,"decision":"UNKNOWN"}]}
                """;
        var result = assistant.matchOnly("贴着8的装置昨天修完后正常，今早运行到最后两分钟又不转了。",
                "深空实验室三楼", after, before, other);
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(after.id());
    }

    @Test
    void oppositeRoutesNeedTheSameEndUnitAndCycle() {
        var same = new Candidate(UUID.randomUUID(), "门口最近的一块屏幕时不时灭两秒再亮。",
                "礼堂往星象馆方向，正要进长廊");
        var otherEnd = new Candidate(UUID.randomUUID(), same.description(), "星象馆往礼堂走，正要进长廊");
        var otherItem = new Candidate(UUID.randomUUID(), "第二块屏幕时不时灭两秒再亮。", same.locationText());
        matches = """
                {"decisions":[{"candidate":0,"decision":"UNKNOWN"},{"candidate":1,"decision":"UNKNOWN"},
                              {"candidate":2,"decision":"UNKNOWN"}]}
                """;
        var result = completeAssistant().matchOnly("最近一直一阵亮一阵灭，连续好几天了。", "从星象馆往礼堂走，刚过了长廊的第一块屏幕",
                same, otherEnd, otherItem);
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(same.id());
    }

    @Test
    void terminalDisplayReadingIsAnOpaqueLocalWitnessAndNeverLeavesInTheCandidate() {
        var actual = new Candidate(UUID.randomUUID(), "显示停滞", "四楼 北侧",
                new DuplicateFeatures("屏上的号码不更新，最后一个是Q82。", "四楼北侧星图展台"));
        var other = new Candidate(UUID.randomUUID(), "显示停滞", "四楼 北侧",
                new DuplicateFeatures("屏一直停在Q87", "四楼北侧星图展台"));
        matches = """
                {"decisions":[{"candidate":0,"decision":"UNKNOWN"},{"candidate":1,"decision":"UNKNOWN"}]}
                """;
        var result = completeAssistant().matchOnly("号码屏停在Q82不动。", "四层北边星图展台", actual, other);
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(actual.id());
        assertThat(mapper.readTree(requests.element()).get("candidates").toString())
                .doesNotContain("Q82", "Q87", "星图");
        assertThat(result.trace().toString()).doesNotContain("Q82", "Q87", "星图");
    }

    @Test
    void complementaryMotionNeedsBothTheSameIdentifiedEntranceAndIndependentMechanicalEvidence() {
        var right = new Candidate(UUID.randomUUID(), "支撑臂的一端垂下来，必须手扶着慢慢合上。", "南区星象实验室后出口");
        var wrong = new Candidate(UUID.randomUUID(), right.description(), "南区星象实验室前出口");
        var weak = new Candidate(UUID.randomUUID(), "有时需要手扶着慢慢关。", right.locationText());
        matches = """
                {"decisions":[{"candidate":0,"decision":"UNKNOWN"},{"candidate":1,"decision":"UNKNOWN"},
                              {"candidate":2,"decision":"UNKNOWN"}]}
                """;
        var result = completeAssistant().matchOnly("从后门出来，松手后砰地撞上门框。坐在第三排都能听到。",
                "南区星象实验室", right, wrong, weak);
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(right.id());
        assertThat(result.trace().supplemented()).containsExactly(0);
    }

    @Test
    void missingDecisionDiscardsAllMatchesButKeepsDraftAndDoesNotRetry() {
        matches = """
                {"decisions":[{"candidate":0,"decision":"SAME_FIXTURE"}]}
                """;
        var another = new Candidate(UUID.randomUUID(), "水管漏水", "东侧");
        var result = completeAssistant().suggest(input("图书馆", CANDIDATE, another));
        assertThat(result.available()).isTrue();
        assertThat(result.draft()).isNotNull();
        assertThat(result.matchingAvailable()).isFalse();
        assertThat(result.matches()).isEmpty();
        assertThat(requests).hasSize(2);
    }

    @Test
    void oldFormatIsNeverSilentlyAcceptedInCompleteMode() {
        matches = "{\"matches\":[]}";
        var result = completeAssistant().matchOnly("水管漏水", "东侧", CANDIDATE);
        assertThat(result.trace().stage()).isEqualTo("COVERAGE");
        assertThat(result.trace().provider()).isNull();
        assertThat(result.failureCode()).isEqualTo("INVALID_RESPONSE");
        assertThat(requests).hasSize(1);
    }

    private Suggestion suggest(String background, Candidate... candidates) {
        return assistant("test-key", Duration.ofSeconds(2)).suggest(input(background, candidates));
    }

    private Input input(String background, Candidate... candidates) {
        return new Input("511教室漏水，联系人张三，１３８-００００-００００，student@example.test", "东侧",
                "图书馆", background, List.of(CATEGORY), List.of(candidates));
    }

    @Test
    void rejectsObjectWithNumericKeyMasqueradingAsChoices() {
        objectChoices = true;
        var result = assistant("test-key", Duration.ofSeconds(2)).matchOnly("水管漏水", "东侧", CANDIDATE);
        assertThat(result.failureCode()).isEqualTo("INVALID_RESPONSE");
        assertThat(result.matches()).isEmpty();
        assertThat(result.trace().stage()).isEqualTo("ENVELOPE");
        assertThat(result.trace().provider()).isNull();
    }

    @Test
    void tracesOffsetsAfterWithholdingAnInteriorCandidateAndSeparatesConflictFromOmission() {
        var a = new Candidate(new UUID(9, 23), "水管漏水", "三楼");
        var privateItem = new Candidate(UUID.randomUUID(), "联系李老师", "二楼");
        var b = new Candidate(new UUID(1, 5001), "水管漏水", "二楼");
        matches = """
                {"matches":[{"candidate":1,"reason":"SAME_FIXTURE"},{"candidate":0,"reason":"SAME_FIXTURE"}]}
                """;
        var result = assistant("test-key", Duration.ofSeconds(2)).matchOnly("漏水", "二楼", a, privateItem, b);
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(b.id());
        assertThat(result.trace().sent()).containsExactly(0, 2);
        assertThat(result.trace().provider()).extracting(Selection::candidate).containsExactly(1, 0);
        assertThat(result.trace().rejected()).containsExactly(0);
        assertThat(result.trace().supplemented()).isEmpty();
        assertThat(result.trace().toString()).doesNotContain("老师", "漏水", b.id().toString());
        assertThat(requests).singleElement().satisfies(body -> assertThat(body).doesNotContain("老师", b.id().toString()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"matches\":[{\"candidate\":0,\"reason\":\"SAME_FIXTURE\"},{\"candidate\":0,\"reason\":\"SAME_FIXTURE\"}]}",
            "{\"matches\":[{\"candidate\":-1,\"reason\":\"SAME_FIXTURE\"}]}",
            "{\"matches\":[{\"candidate\":\"0\",\"reason\":\"SAME_FIXTURE\"}]}",
            "{\"matches\":[{\"candidate\":3,\"reason\":\"SAME_FIXTURE\"}]}",
            "{\"matches\":null}", "{\"matches\":["})
    void neverTreatsInvalidSelectionsAsAValidEmptyReply(String content) {
        matches = content;
        var result = assistant("test-key", Duration.ofSeconds(2)).matchOnly("漏水", "二楼", CANDIDATE);
        assertThat(result.failureCode()).isEqualTo("INVALID_RESPONSE");
        assertThat(result.trace().stage()).isIn("CONTENT", "SELECTION");
        assertThat(result.trace().provider()).isNull();
        assertThat(result.matches()).isEmpty();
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
    void comparesSeveralCandidatesWithoutDraftingOrForwardingTheirIds() {
        var second = new Candidate(UUID.randomUUID(), "给排水 滴水", "二楼");
        matches = """
                {"matches":[{"candidate":1,"reason":"SAME_FIXTURE"},{"candidate":0,"reason":"SAME_FIXTURE"}]}
                """;
        var assistant = assistant("test-key", Duration.ofSeconds(2));
        var result = assistant.matchOnly("漏水，联系人小李", "二楼", CANDIDATE, second);
        assertThat(result.available()).isTrue();
        assertThat(result.matches()).extracting(Match::ticketId).containsExactly(second.id(), CANDIDATE.id());
        assertThat(requests).singleElement().satisfies(body -> {
            assertThat(mapper.readTree(body).path("candidates").size()).isEqualTo(2);
            assertThat(body).startsWith("{\"report\":{\"description\":")
                    .contains("\"candidates\":[{\"description\":");
            assertThat(body).doesNotContain("小李", "categories", second.id().toString(), CANDIDATE.id().toString());
        });
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException().isThrownBy(
                () -> assistant.matchOnly("漏水", "二楼", new Candidate[21]));
        assertThat(requests).hasSize(1);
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

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void oneSlowResponseKeepsTheOtherWithoutRetry(boolean slowDraft) {
        stallDraft = slowDraft;
        stallMatching = !slowDraft;
        var result = assistant("test-key", Duration.ofMillis(450)).suggest(input("图书馆", CANDIDATE));
        assertThat(bothStarted.getCount()).isZero();
        assertThat(requests).hasSize(2);
        assertThat(result.available()).isTrue();
        assertThat(result.matchingAvailable()).isEqualTo(slowDraft);
        if (slowDraft) {
            assertThat(result.draft()).isNull();
            assertThat(result.matches()).extracting(Match::ticketId).containsExactly(CANDIDATE.id());
        } else {
            assertThat(result.draft()).isNotNull();
            assertThat(result.matches()).isEmpty();
        }
    }

    @Test
    void stalledMatchBodyCannotTriggerLocalSupplementOrRetry() {
        matches = "{\"matches\":[]}";
        stallMatching = true;
        var old = new Candidate(UUID.randomUUID(), "坐板往上翘", "阶梯厅从后数第四排临走道");
        var result = assistant("test-key", Duration.ofMillis(400))
                .matchOnly("座椅翻板放下去自己弹回来。", "阶梯厅六排座位，第三排靠过道", old);
        assertThat(result.failureCode()).isEqualTo("TIMEOUT");
        assertThat(result.matches()).isEmpty();
        assertThat(requests).hasSize(1);
    }

    @Test
    void stalledHeadersFailClosedWithoutRetry() {
        stallHeaders = true;
        var result = assistant("test-key", Duration.ofMillis(250)).matchOnly("水管漏水", "东侧", CANDIDATE);
        assertThat(result.failureCode()).isEqualTo("TIMEOUT");
        assertThat(result.matches()).isEmpty();
        assertThat(requests).hasSize(1);
    }

    @Test
    void rejectedStatusDoesNotWaitForTheErrorBodyOrConsumeAnotherRequest() {
        status = 429;
        stall = true;
        var result = assistant("test-key", Duration.ofMillis(600)).matchOnly("水管漏水", "东侧", CANDIDATE);
        assertThat(result.failureCode()).isEqualTo("HTTP_429");
        assertThat(result.matches()).isEmpty();
        assertThat(requests).hasSize(1);
    }

    @Test
    void expiredBudgetNeverStartsAnExchange() {
        var assistant = assistant("test-key", Duration.ofNanos(1));
        assertThat(assistant.suggest(input("图书馆", CANDIDATE)).available()).isFalse();
        assertThat(assistant.matchOnly("漏水", "东侧", CANDIDATE).failureCode()).isEqualTo("TIMEOUT");
        assertThat(requests).isEmpty();
    }

    @Test
    void truncatedEvenIfParseableNeverTriggersSeatSupplement() {
        finishReason = "length";
        matches = "{\"matches\":[]}";
        var candidate = new Candidate(UUID.randomUUID(), "坐板往上翘", "阶梯厅从后数第四排临走道");
        var result = assistant("test-key", Duration.ofSeconds(2))
                .matchOnly("座椅翻板放下去自己弹回来。", "阶梯厅六排座位，第三排靠过道", candidate);
        assertThat(result.failureCode()).isEqualTo("INVALID_RESPONSE");
        assertThat(result.matches()).isEmpty();
        assertThat(requests).hasSize(1);
    }

    @Test
    void acceptsTwentyCompleteDecisionsInOneResponse() {
        var candidates = IntStream.range(0, 20).mapToObj(i -> new Candidate(UUID.randomUUID(), "水管漏水", "东侧"))
                .toArray(Candidate[]::new);
        matches = mapper.writeValueAsString(Map.of("matches", IntStream.range(0, 20)
                .mapToObj(i -> Map.of("candidate", 19 - i, "reason", "SAME_LOCATION_AND_FAULT")).toList()));
        var result = assistant("test-key", Duration.ofSeconds(2)).matchOnly("水管漏水", "东侧", candidates);
        assertThat(result.available()).isTrue();
        assertThat(result.matches()).extracting(Match::ticketId)
                .containsExactlyElementsOf(List.of(candidates).reversed().stream().map(Candidate::id).toList());
        assertThat(requests).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://agi.tongji.edu.cn/v1/", "https://agi.tongji.edu.cn/v1/chat/completions"})
    void campusFlashLimitsOutputByTaskWithoutMakingANetworkCall(String address) {
        var settings = new AiProperties(URI.create(address), "DeepSeek-V4.1-Flash", "test-key", Duration.ofSeconds(25));
        var assistant = new ReportAssistant(settings, mapper, false);
        assertThat(assistant.usesCompleteDecisions()).isFalse();
        for (int count : List.of(1, 3, 20)) {
            var data = Map.of("candidates", Collections.nCopies(count, Map.of("description", "座板回弹")));
            var payload = mapper.readTree(assistant.requestBody("核对", data));
            assertThat(payload.at("/chat_template_kwargs/thinking")).isEqualTo(mapper.getNodeFactory().booleanNode(false));
            assertThat(payload.path("max_tokens").asInt()).isEqualTo(128 + 64 * count);
            assertThat(payload.has("thinking")).isFalse();
            assertThat(payload.toString()).doesNotContain("test-key");
            assertThat(mapper.readTree(payload.at("/messages/1/content").stringValue()).path("candidates").size())
                    .isEqualTo(count);
        }
        var draftPayload = mapper.readTree(assistant.requestBody("草稿", Map.of("categories", List.of("照明"))));
        var complete = new ReportAssistant(settings, mapper);
        assertThat(complete.usesCompleteDecisions()).isTrue();
        var data = Map.of("candidates", List.of(Map.of("candidate", 0)));
        assertThat(mapper.readTree(complete.requestBody("查重", data)).path("temperature").asInt(-1)).isZero();
        assertThat(mapper.readTree(assistant.requestBody("查重", data)).has("temperature")).isFalse();
        assertThat(mapper.readTree(complete.requestBody("草稿", Map.of())).has("temperature")).isFalse();
        assertThat(draftPayload.at("/chat_template_kwargs/thinking")).isEqualTo(mapper.getNodeFactory().booleanNode(false));
        assertThat(draftPayload.path("max_tokens").asInt()).isEqualTo(2048);
        assertThat(requests).isEmpty();
    }

    @Test
    void defaultAndExplicitSpringProtocolMatchOnlyTheTestedDeployment() {
        var context = new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withBean(AiProperties.class, () -> new AiProperties(URI.create("https://agi.tongji.edu.cn/v1"),
                        "DeepSeek-V4.1-Flash", "test-key", Duration.ofSeconds(2)))
                .withBean(tools.jackson.databind.ObjectMapper.class, () -> mapper)
                .withUserConfiguration(ReportAssistant.class);
        context.run(ctx -> assertThat(ctx.getBean(ReportAssistant.class).usesCompleteDecisions()).isTrue());
        context.withPropertyValues("fixhere.ai.complete-decisions=false")
                .run(ctx -> assertThat(ctx.getBean(ReportAssistant.class).usesCompleteDecisions()).isFalse());
        var disabled = new AiProperties(null, "", "", Duration.ofSeconds(2));
        assertThat(new ReportAssistant(disabled, mapper).usesCompleteDecisions()).isFalse();
        assertThat(requests).isEmpty();
    }

    @Test
    void fullProtocolCoversTwentyItemsWithOneCallAndStableOffsets() {
        var candidates = IntStream.range(0, 20).mapToObj(i ->
                new Candidate(new UUID(0xA, i * 73L), "运行异常", "东区")).toArray(Candidate[]::new);
        matches = mapper.writeValueAsString(Map.of("decisions", IntStream.range(0, 20)
                .mapToObj(i -> new Decision(19 - i, i % 2 == 0 ? "SAME_LOCATION_AND_FAULT" : "UNKNOWN")).toList()));
        var result = completeAssistant().matchOnly("运行异常", "东区", candidates);
        assertThat(result.available()).isTrue();
        assertThat(result.trace().decisions()).hasSize(20);
        assertThat(result.matches()).extracting(Match::ticketId).containsExactlyElementsOf(
                IntStream.range(0, 10).mapToObj(i -> candidates[2 * i + 1].id()).toList());
        assertThat(requests).hasSize(1);
    }

    @Test
    void otherEndpointsAndModelsKeepTheCompatibleBody() {
        for (var entry : Map.of("https://agi.tongji.edu.cn/v1", "Other",
                "https://agi.tongji.edu.cn/another/v1", "DeepSeek-V4.1-Flash",
                "https://agi.tongji.edu.cn.example.test/v1", "DeepSeek-V4.1-Flash",
                "http://127.0.0.1/v1", "DeepSeek-V4.1-Flash").entrySet()) {
            var settings = new AiProperties(URI.create(entry.getKey()), entry.getValue(), "test-key", Duration.ofSeconds(1));
            var assistant = new ReportAssistant(settings, mapper);
            assertThat(assistant.usesCompleteDecisions()).isFalse();
            var payload = mapper.readTree(assistant.requestBody("核对", Map.of("candidates", List.of("漏水"))));
            assertThat(payload.propertyNames()).containsExactlyInAnyOrder("model", "messages", "stream", "response_format");
        }
        assertThat(requests).isEmpty();
    }
}
