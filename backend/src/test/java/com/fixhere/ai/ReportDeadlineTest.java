package com.fixhere.ai;

import com.fixhere.ai.ReportAssistant.Candidate;
import com.fixhere.ai.ReportAssistant.Input;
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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

class ReportDeadlineTest {
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final Candidate candidate = new Candidate(UUID.randomUUID(), "水管漏水", "东侧");
    private final CountDownLatch decoding = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final AtomicInteger requests = new AtomicInteger();
    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                requests.incrementAndGet();
                String data = mapper.readTree(exchange.getRequestBody()).at("/messages/1/content").stringValue();
                String content = mapper.readTree(data).has("candidates")
                        ? """
                          {"matches":[{"candidate":0,"reason":"SAME_FIXTURE"}]}
                          """
                        : """
                          {"draft":{"title":"水管漏水","description":"水管漏水","category":null,"locationText":"东侧"},"locationHint":null}
                          """;
                var choice = Map.of("message", Map.of("content", content));
                byte[] body = mapper.writeValueAsBytes(Map.of("choices", List.of(choice)));
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        release.countDown();
        server.stop(0);
    }

    private ReportAssistant slowDecoder(boolean slowDraft) {
        var base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        var settings = new AiProperties(base, "offline", "mock", Duration.ofMillis(800));
        return new ReportAssistant(settings, mapper) {
            @Override
            JsonNode decode(byte[] body) {
                var node = super.decode(body);
                if (node.has("draft") == slowDraft) {
                    decoding.countDown();
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
                return node;
            }
        };
    }

    // A complete HTTP response can still block while decoding. Only release it after the caller returns.
    private <T> T whileDecoding(Callable<T> call) throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var pending = executor.submit(call);
            try {
                assertThat(decoding.await(2, TimeUnit.SECONDS)).as("response body received").isTrue();
                return pending.get(1600, TimeUnit.MILLISECONDS);
            } catch (TimeoutException ex) {
                throw new AssertionError("Caller waited for the blocked decoder past the shared deadline", ex);
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void lateMatchCannotBlockOrSupplyAResult() throws Exception {
        var assistant = slowDecoder(false);
        var result = whileDecoding(() -> assistant.matchOnly("水管漏水", "东侧", candidate));
        assertThat(result.failureCode()).isEqualTo("TIMEOUT");
        assertThat(result.available()).isFalse();
        assertThat(result.matches()).isEmpty();
        assertThat(requests.get()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void lateBranchDoesNotBlockOrDiscardOnTimeBranch(boolean slowDraft) throws Exception {
        var assistant = slowDecoder(slowDraft);
        var input = new Input("水管漏水", "东侧", "图书馆", "", List.of(), List.of(candidate));
        var result = whileDecoding(() -> assistant.suggest(input));
        assertThat(result.available()).isTrue();
        assertThat(result.matchingAvailable()).isEqualTo(slowDraft);
        if (slowDraft) {
            assertThat(result.draft()).isNull();
            assertThat(result.matches()).extracting(Match::ticketId).containsExactly(candidate.id());
        } else {
            assertThat(result.draft().title()).isEqualTo("水管漏水");
            assertThat(result.matches()).isEmpty();
        }
        assertThat(requests.get()).isEqualTo(2);
    }
}
