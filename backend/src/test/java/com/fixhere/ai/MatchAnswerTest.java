package com.fixhere.ai;

import com.fixhere.ai.ReportAssistant.Decision;
import com.fixhere.ai.ReportAssistant.Selection;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MatchAnswerTest {
    private final JsonMapper mapper = JsonMapper.builder().build();

    @ParameterizedTest
    @ValueSource(strings = {
            "null", "{}", "[]", "{\"decisions\":[]}", "{\"decisions\":null}",
            "{\"matches\":[],\"decisions\":[{\"candidate\":0,\"decision\":\"DIFFERENT\"}]}",
            "{\"decisions\":[{\"candidate\":0,\"decision\":\"SAME_FIXTURE\",\"extra\":false}]}",
            "{\"decisions\":[{\"candidate\":0,\"decision\":\" SAME_FIXTURE\"}]}",
            "{\"decisions\":[{\"candidate\":0,\"decision\":\"MAYBE\"}]}",
            "{\"decisions\":[{\"candidate\":0,\"decision\":null}]}",
            "{\"decisions\":[{\"candidate\":0,\"reason\":\"UNKNOWN\"}]}",
            "{\"decisions\":[{\"candidate\":false,\"decision\":\"UNKNOWN\"}]}",
            "{\"decisions\":[{\"candidate\":0.0,\"decision\":\"UNKNOWN\"}]}",
            "{\"decisions\":[{\"candidate\":-1,\"decision\":\"UNKNOWN\"}]}",
            "{\"decisions\":[{\"candidate\":1,\"decision\":\"UNKNOWN\"}]}",
            "{\"decisions\":[{\"candidate\":\"0\",\"decision\":\"UNKNOWN\"}]}",
            "{\"decisions\":[{\"candidate\":4294967296,\"decision\":\"UNKNOWN\"}]}"
    })
    void failsClosedOnMalformedRows(String data) {
        assertThatThrownBy(() -> MatchAnswer.read(mapper.readTree(data), 1, true))
                .isInstanceOf(MatchAnswer.Incomplete.class);
    }

    @Test
    void contradictoryDuplicateDoesNotCountAsFullCoverage() {
        var node = mapper.readTree("""
                {"decisions":[{"candidate":0,"decision":"SAME_FIXTURE"},{"candidate":0,"decision":"DIFFERENT"}]}
                """);
        assertThatThrownBy(() -> MatchAnswer.read(node, 2, true)).isInstanceOf(MatchAnswer.Incomplete.class);
        assertThatThrownBy(() -> MatchAnswer.read(node, 2, false)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void everyFourStateCombinationIsMappedByIdEvenInReverseOrder() {
        var codes = List.of("UNKNOWN", "DIFFERENT", "SAME_FIXTURE", "SAME_LOCATION_AND_FAULT");
        for (int combination = 0; combination < 64; combination++) {
            int bits = combination;
            var rows = IntStream.range(0, 3).mapToObj(i -> new Decision(i, codes.get(bits >> (2 * i) & 3))).toList();
            var node = mapper.readTree(mapper.writeValueAsBytes(Map.of("decisions", rows.reversed())));
            var answer = MatchAnswer.read(node, 3, true);
            assertThat(answer.decisions()).isEqualTo(rows);
            assertThat(answer.selections()).isEqualTo(rows.stream()
                    .filter(row -> codes.indexOf(row.decision()) >= 2)
                    .map(row -> new Selection(row.candidate(), row.decision())).toList());
        }
    }

    @Test
    void preservesLegacyWhitespaceAndLengthChecksWithoutRelaxingDecisions() {
        String padded = " SAME_FIXTURE ";
        var valid = mapper.readTree(mapper.writeValueAsBytes(Map.of("matches", List.of(new Selection(0, padded)))));
        assertThat(MatchAnswer.read(valid, 1, false).selections()).containsExactly(new Selection(0, "SAME_FIXTURE"));
        var longReason = new Selection(0, padded + " ".repeat(40));
        var invalid = mapper.readTree(mapper.writeValueAsBytes(Map.of("matches", List.of(longReason))));
        assertThatThrownBy(() -> MatchAnswer.read(invalid, 1, false)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsTwentyExplicitNegativesAndRecognizesOmissions() {
        var rows = IntStream.range(0, 20).mapToObj(i -> new Decision(i, "DIFFERENT")).toList();
        var node = mapper.readTree(mapper.writeValueAsBytes(Map.of("decisions", rows)));
        assertThat(MatchAnswer.read(node, 20, true).selections()).isEmpty();
        assertThatThrownBy(() -> MatchAnswer.read(node, 19, true)).isInstanceOf(MatchAnswer.Incomplete.class);
        assertThatThrownBy(() -> MatchAnswer.read(mapper.readTree("{\"matches\":[]}"), 20, true))
                .isInstanceOf(MatchAnswer.Incomplete.class);
    }
}
