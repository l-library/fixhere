package com.fixhere.ai;

import com.fixhere.ai.ReportAssistant.Decision;
import com.fixhere.ai.ReportAssistant.Selection;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/** Validate the whole reply before mapping a single index to an internal ticket. */
record MatchAnswer(List<Selection> selections, List<Decision> decisions) {
    static final class Incomplete extends IllegalArgumentException {}

    static MatchAnswer read(JsonNode root, int count, boolean complete) {
        String key = complete ? "decisions" : "matches";
        JsonNode rows = root.path(key);
        if (!root.isObject() || root.size() != 1 || !rows.isArray() || rows.size() > count
                || complete && rows.size() != count) throw invalid(complete);
        var byIndex = new Decision[count];
        var positive = new ArrayList<Selection>();
        for (JsonNode row : rows) {
            JsonNode number = row.path("candidate");
            JsonNode value = row.path(complete ? "decision" : "reason");
            if (!row.isObject() || row.size() != 2 || !number.isInt() || !value.isString()) throw invalid(complete);
            int i = number.intValue();
            if (i < 0 || i >= count || byIndex[i] != null) throw invalid(complete);
            String code = value.stringValue();
            if (!complete) {
                // Legacy responses historically allowed surrounding whitespace within 40 characters.
                if (code.length() > 40) throw invalid(false);
                code = code.strip();
            }
            switch (code) {
                case "SAME_FIXTURE", "SAME_LOCATION_AND_FAULT" -> {
                    if (!complete) positive.add(new Selection(i, code));
                }
                case "DIFFERENT", "UNKNOWN" -> {
                    if (!complete) throw invalid(false);
                }
                default -> throw invalid(complete);
            }
            byIndex[i] = new Decision(i, code);
        }
        if (!complete) return new MatchAnswer(List.copyOf(positive), null);
        // Unique in-range indices and exactly count entries prove full coverage.
        // Resolve in sent order, so an answer permutation cannot reorder the suggestions.
        for (var row : byIndex) {
            if (row.decision().startsWith("SAME_")) positive.add(new Selection(row.candidate(), row.decision()));
        }
        return new MatchAnswer(List.copyOf(positive), List.of(byIndex));
    }

    private static IllegalArgumentException invalid(boolean complete) {
        return complete ? new Incomplete() : new IllegalArgumentException();
    }
}
