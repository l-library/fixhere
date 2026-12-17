package com.fixhere.tickets;

import com.fixhere.ai.ReportAssistant;
import com.fixhere.config.AiProperties;
import java.net.URI;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.convert.DurationStyle;
import tools.jackson.databind.json.JsonMapper;

/** Test classpath only. Invoked explicitly by scripts/evaluate_duplicates.py. */
public final class DuplicateEvaluation {
    // Do not consume the rest of a run when the campus gateway itself cannot be reached.
    static final Set<String> STOP = Set.of("HTTP_401", "HTTP_403", "HTTP_429", "TLS", "DNS", "CONNECT");

    record Pair(String id, String description, String location, String candidateDescription,
                String candidateLocation) {}

    static AiProperties campusSettings() {
        var env = System.getenv();
        var settings = new AiProperties(URI.create(env.get("FIXHERE_AI_BASE_URL")), env.get("FIXHERE_AI_MODEL"),
                env.get("FIXHERE_AI_API_KEY"), DurationStyle.detectAndParse(env.getOrDefault("FIXHERE_AI_TIMEOUT", "25s")));
        if (!settings.configured()
                || !"https://agi.tongji.edu.cn/v1/chat/completions".equals(settings.chatEndpoint().toString())) {
            throw new IllegalArgumentException();
        }
        return settings;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1 || !"--live".equals(args[0])) throw new IllegalArgumentException();
        var results = System.out;
        System.setOut(System.err); // Keep framework logging out of the JSONL evidence stream.
        var settings = campusSettings();
        var mapper = JsonMapper.builder().build();
        var pairs = mapper.readValue(System.in, Pair[].class);
        var seen = new HashSet<String>();
        if (pairs.length > 24) throw new IllegalArgumentException();
        for (Pair pair : pairs) {
            if (!pair.id().matches("D0(0[1-9]|1[0-9]|2[0-4])") || !seen.add(pair.id())) {
                throw new IllegalArgumentException();
            }
        }
        var assistant = new ReportAssistant(settings, mapper);
        for (Pair pair : pairs) {
            // No category is provided by the sample. Never forward raw candidate text.
            var candidate = ReportSuggestions.candidate(UUID.randomUUID(), "",
                    pair.candidateDescription(), pair.candidateLocation(), assistant.usesCompleteDecisions());
            var match = assistant.matchOnly(pair.description(), pair.location(), candidate);
            String status = match.available() ? (match.matches().isEmpty() ? "NO_MATCH" : "MATCH") : match.failureCode();
            results.println(mapper.writeValueAsString(Map.of("id", pair.id(), "status", status)));
            if (results.checkError()) throw new IllegalStateException();
            if (STOP.contains(status)) break;
        }
    }
}
