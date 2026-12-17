package com.fixhere.ai;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class FailureSequenceTest {
    private static final String SITE = "西区四层天文演示厅，设备编号TV06";

    @ParameterizedTest
    @ValueSource(strings = {
            "运行三秒就停了。", "今天试了几次，还是运行三秒就停。",
            "昨天几秒就停，今天又能正常运行了。", "昨晚运行几秒就停，今早修好，一直正常。",
            "昨晚一启动就停，今天开机几秒就停，换到旁边那台还是一样。",
            "昨晚工作三秒就停，今早运行一直正常。", "昨天有人说运行三秒就停，今天复查没再停。",
            "昨晚运行几秒就停，今天还是没问题。", "昨晚启动后完全不转，今晨仍然不转。",
            "昨天运行几秒就停，今天已恢复，现在是下一台没电。",
            "昨晚运行几秒就停，今天还是启动三秒就停，设备编号TV08。"
    })
    void timeOrCodeAloneNeverSupportsAnUnknown(String text) {
        var report = new DuplicateFeatures("昨天运行五秒便停了，今天再试还是这样。", SITE);
        assertThat(report.sameLocatedSequence(new DuplicateFeatures(text, SITE))).isFalse();
    }

    @Test
    void distinguishStatesThatAlternateAndMakeSureTheSameObjectIsLocated() {
        var a = new DuplicateFeatures("时不时一阵亮一阵灭", "从东馆往天文馆走，过了天桥第一块显示屏");
        var b = new DuplicateFeatures("最近的一块显示屏总是灭几秒再亮。", "天文馆往东馆走，刚要上桥");
        var c = new DuplicateFeatures("最近的一块显示屏总是有电一阵没电一阵。", "天文馆往东馆走，刚要上桥");
        assertThat(a.sameLocatedSequence(b)).isTrue();
        assertThat(b.sameLocatedSequence(a)).isTrue();
        assertThat(a.sameLocatedSequence(c)).isFalse();
        for (String other : new String[]{"天文馆往东馆走，正要进隧道", "东馆往天文馆走，刚要上桥",
                "天文馆往东馆走，刚要上桥，第二块", "天文馆往东馆走，中间", "星象厅往东馆走，正要上桥"}) {
            assertThat(a.sameLocatedSequence(new DuplicateFeatures("最近的一块显示屏总是灭几秒再亮。", other)))
                    .as(other).isFalse();
        }
    }

    @Test
    void compareTheEntityAndNotJustTheFirstTwoCharactersOfItsName() {
        var a = new DuplicateFeatures("时不时一阵亮一阵灭", "从西馆往星象厅走，过了天桥第一台银色仪器");
        var b = new DuplicateFeatures("最近的一台银色电脑总是灭几秒再亮。", "星象厅往西馆走，刚要上桥");
        assertThat(a.sameLocatedSequence(b)).isFalse();
    }
}
