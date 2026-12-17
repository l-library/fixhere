package com.fixhere.ai;

import com.fixhere.config.AiProperties;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Single-request, test-classpath only. Restricted to the frozen synthetic evaluation fixture. */
public final class DiagnosticAssistant extends ReportAssistant {
    private final JsonMapper json;
    private volatile JsonNode request;
    private volatile String content;

    public DiagnosticAssistant(AiProperties settings, JsonMapper json) {
        super(settings, json, Boolean.getBoolean("fixhere.test.complete-decisions"));
        this.json = json;
    }

    @Override
    byte[] requestBody(String prompt, Map<String, ?> data) {
        if (!data.containsKey("candidates") || request != null) throw new IllegalStateException();
        // Reproduce a historical wire layout without reading the old candidate text or answers.
        var ordered = new LinkedHashMap<String, Object>();
        ordered.put("report", layout(data.get("report")));
        ordered.put("candidates", ((List<?>) data.get("candidates")).stream().map(this::layout).toList());
        if (Boolean.getBoolean("fixhere.test.candidates-first")) ordered.putLast("report", ordered.get("report"));
        byte[] bytes = super.requestBody(prompt, ordered);
        request = json.readTree(bytes);
        return bytes;
    }

    private Object layout(Object summary) {
        if (!Boolean.getBoolean("fixhere.test.location-first")) return summary;
        var fields = (Map<?, ?>) summary;
        var ordered = new LinkedHashMap<String, Object>();
        if (fields.containsKey("candidate")) ordered.put("candidate", fields.get("candidate"));
        ordered.put("locationText", fields.get("locationText"));
        ordered.put("description", fields.get("description"));
        if (fields.containsKey("comparison")) ordered.put("comparison", fields.get("comparison"));
        return ordered;
    }

    @Override
    JsonNode decode(byte[] bytes) {
        JsonNode result = super.decode(bytes);
        // Never capture authorization headers, hidden reasoning or arbitrary gateway error bodies.
        content = json.readTree(bytes).at("/choices/0/message/content").stringValue();
        return result;
    }

    public JsonNode request() { return request; }

    public String validatedContent(Matching result) {
        // An invalid response could contain private data. Keep its stage, never its free text.
        return result.trace().provider() == null ? null : content;
    }
}
