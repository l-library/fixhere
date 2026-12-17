package com.fixhere.tickets;

import com.fixhere.ai.ReportAssistant;
import com.fixhere.ai.DiagnosticAssistant;
import com.fixhere.ai.ReportAssistant.Candidate;
import com.fixhere.config.AiProperties;
import java.io.PrintStream;
import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/** Single pass over the frozen fictional groups. Labels stay in the offline scorer. */
public final class GroupedDuplicateEvaluation {
    record Existing(String id, String category, String description, String location) {}
    record Group(String id, String description, String location, List<Existing> candidates) {}

    public static void main(String[] args) throws Exception {
        AiProperties settings;
        boolean diagnostics = args.length > 1 && "--diagnostics".equals(args[args.length - 1]);
        int size = diagnostics ? args.length - 1 : args.length;
        if (size == 1 && "--live".equals(args[0])) {
            settings = DuplicateEvaluation.campusSettings();
        } else if (size == 2 && "--loopback".equals(args[0])) {
            var url = URI.create("http://127.0.0.1:" + Integer.parseInt(args[1]) + "/v1");
            settings = new AiProperties(url, "offline", "mock", Duration.ofSeconds(3));
        } else throw new IllegalArgumentException();
        var output = System.out;
        System.setOut(System.err);
        var mapper = JsonMapper.builder().build();
        var assistant = new ReportAssistant(settings, mapper);
        var groups = mapper.readValue(System.in, Group[].class);
        // Only loopback replay can use a subset. Keep the live evaluation fixed at twelve groups.
        if ("--live".equals(args[0]) && groups.length != 12) throw new IllegalArgumentException();
        if (diagnostics) {
            var seen = new java.util.HashSet<String>();
            if (groups.length < 1 || groups.length > 12) throw new IllegalArgumentException();
            for (var group : groups) {
                if (!seen.add(group.id())) throw new IllegalArgumentException();
            }
            for (var group : groups) {
                if (!run(new Group[]{group}, new DiagnosticAssistant(settings, mapper), mapper, output)) break;
            }
        } else run(groups, assistant, mapper, output);
    }

    static boolean run(Group[] groups, ReportAssistant assistant, JsonMapper mapper, PrintStream output) {
        if (groups.length < 1 || groups.length > 12) throw new IllegalArgumentException();
        String previous = "";
        for (var group : groups) {
            var items = group.candidates();
            String prefix = assistant instanceof DiagnosticAssistant ? "[GHIJ]" : "G";
            if (!group.id().matches(prefix + "(?:0[1-9]|1[0-2])") || group.id().compareTo(previous) <= 0
                    || items.size() < 2 || items.size() > 3
                    || items.stream().anyMatch(c -> !c.id().matches(group.id() + "[ABC]"))
                    || items.stream().map(Existing::id).distinct().count() != items.size()) {
                throw new IllegalArgumentException();
            }
            previous = group.id();
            var keys = new HashMap<UUID, String>();
            var candidates = items.stream().map(item -> {
                var key = UUID.randomUUID();
                keys.put(key, item.id());
                return ReportSuggestions.candidate(key, item.category(), item.description(), item.location(),
                        assistant instanceof DiagnosticAssistant ? Boolean.getBoolean("fixhere.ai.general-evidence")
                                : assistant.usesCompleteDecisions());
            }).toArray(Candidate[]::new);
            long start = System.nanoTime();
            var match = assistant.matchOnly(group.description(), group.location(), candidates);
            long elapsed = (System.nanoTime() - start) / 1_000_000;
            String status = match.available() ? "OK" : match.failureCode();
            var sent = match.trace().sent().stream().map(i -> items.get(i).id()).toList();
            Map<String, Object> record = new HashMap<>(Map.of(
                    "id", group.id(), "elapsed_ms", elapsed, "status", status,
                    "retrieved", items.stream().map(Existing::id).toList(),
                    "sent", sent, "trace", match.trace(),
                    "matches", match.matches().stream().map(m -> keys.get(m.ticketId())).toList()));
            if (assistant instanceof DiagnosticAssistant capture) {
                record.put("request", capture.request());
                record.put("reply", capture.validatedContent(match));
                record.put("withheld", items.stream().map(Existing::id).filter(id -> !sent.contains(id)).toList());
                record.put("evidence", java.util.Arrays.stream(candidates).map(c -> Map.of(
                        "id", keys.get(c.id()), "fault", c.features().faultHint(), "place", c.features().placeHint(),
                        "context", c.features().contextHint())).toList());
                // Fixed eligible fixtures simulate the last DB read. Exercise the real response mapping.
                var dto = ReportSuggestions.project(new ReportAssistant.Suggestion(match.available(), null, null,
                        match.matches(), match.available()), List.of(candidates), ids -> ids.reversed().stream()
                        .map(id -> new ReportDtos.Summary(id, null, null, TicketStatus.IN_PROGRESS, TicketPriority.NORMAL,
                                null, null, "", "", "", "", "", false)).toList());
                record.put("projected", dto.matches().stream().map(m -> keys.get(m.ticket().id())).toList());
                record.put("matchingAvailable", dto.matchingAvailable());
            }
            output.println(mapper.writeValueAsString(record));
            if (output.checkError()) throw new IllegalStateException();
            if (DuplicateEvaluation.STOP.contains(status)) return false;
        }
        return true;
    }
}
