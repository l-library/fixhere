package com.fixhere.tickets;

import com.fixhere.ai.ReportAssistant.Candidate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.assertj.core.api.Assertions.assertThat;

class ObservationSummaryTest {
    private static Candidate item(String text, String location) {
        return ReportSuggestions.candidate(UUID.randomUUID(), "未分类实验装置", text, location, true);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "传动轴启动后根本没转起来|无法转动",
            "轮盘完全不转|无法转动",
            "定位台每次运行三秒就停|短时运行后中断",
            "开启几秒便停止了|短时运行后中断",
            "夹具一碰就晃|受力晃动",
            "卡环随支架一块晃|受力晃动",
            "冷却液沿着外壁往下滴|液体滴落",
            "液体从外壳顶端渗进来|液体渗入",
            "反复调节后还是没有变化|调节无效",
            "导轨总是滑出来，怎么也固定不住|无法固定"
    })
    void retainsActionsAndObservedChangesForUnseenCategories(String description, String fact) {
        assertThat(item(description, "北厅").description()).contains(fact);
    }

    @Test
    void preservesTriggerAndPositionAcrossUnfamiliarDevicesWithoutCopyingNarratives() {
        var observed = item("清晨降雨后，展柜顶边往下滴水，玻璃下面都湿了。", "正门连廊");
        assertThat(observed.description()).contains("液体滴落", "降雨时段").doesNotContain("展柜", "玻璃下面");
        assertThat(observed.locationText()).contains("正门", "上缘");
        assertThat(item("上回下雨滴水，已经修好。", "正门").description()).doesNotContain("降雨时段", "液体滴落");
        assertThat(item("传送机构开始时偶尔卡住，昨晚开始一直卡住。", "中厅").description())
                .contains("间歇转持续");
        assertThat(item("现在已经修好了，连续开机都正常", "北面").description()).doesNotContain("间歇转持续");
    }

    @Test
    void distinguishesNameFromWeatherAndOldFromCurrentObservations() {
        assertThat(item("雨水箱底部开裂，正在向下滴水。", "西侧").description()).doesNotContain("降雨时段");
        assertThat(item("没有下雨，导管漏水。", "西侧").description()).doesNotContain("降雨时段");
        assertThat(item("昨晚完全不转，维修后已恢复正常。", "西侧").description())
                .doesNotContain("无法转动", "昨晚");
        assertThat(item("今早运行到最后就不转了。", "西侧").description()).contains("今早", "无法转动");
        assertThat(item("电机昨天已修复，今早又完全不转了。", "西侧").description())
                .contains("今早", "维修后再发").doesNotContain("昨天");
    }

    @Test
    void aRetestDateAloneIsNotARecurrence() {
        for (String text : new String[]{"昨天已修复，今早再次试用一切正常。", "设备修好后，今天上午重新检查没有异常。",
                "昨天修完，今晨又测了一遍，状态正常。"}) {
            assertThat(item(text, "南侧实验室").description()).as(text).doesNotContain("维修后再发");
        }
    }

    @Test
    void aCompletedRecoveryStopsOldEffectsButNotANegationOrANewEvent() {
        for (String s : new String[]{"恢复了。", "后来恢复了。", "已正常。", "修完后正常。", "问题已排除。"}) {
            assertThat(item("今天临近结束时完全不转。" + s, "实验厅").description())
                    .as(s).doesNotContain("无法转动", "维修后再发");
        }
        assertThat(item("设备完全不转，仍未恢复正常。", "实验厅").description()).contains("无法转动");
        assertThat(item("昨天恢复了，今早又完全不转。", "实验厅").description())
                .contains("维修后再发", "无法转动");
    }

    @Test
    void separatesRelativePositionFromUncertainFactsAndKeepsUnrestrictedTextLocal() {
        var known = item("控制面板没反应，联系赵老师 13800001111", "面向星云模型右手边的第一排");
        assertThat(known.locationText()).contains("面向参照物右侧").doesNotContain("星云");
        assertThat(known.description()).doesNotContain("赵老师", "138", "星云");
        assertThat(item("无法打开","大概是三楼左边").locationText()).contains("位置待确认").doesNotContain("三楼","左侧");
    }

    @Test
    void categoriesCannotSuppressOrCreateEvidenceAndDoNotLeakUnrestrictedComponents() {
        String text = "恒星演示装置的传动轴根本没转起来";
        var unnamed = ReportSuggestions.candidate(UUID.randomUUID(), "", text, "", true);
        assertThat(unnamed.description()).contains("传动部位", "无法转动").doesNotContain("恒星");
        assertThat(item(text, "").description()).isEqualTo("未分类实验装置 " + unnamed.description());
        assertThat(item("传动轴是好的，夹具一推就晃", "").description())
                .contains("受力晃动", "固定部位").doesNotContain("传动部位");
        assertThat(ReportSuggestions.candidate(UUID.randomUUID(), "", text, "").description())
                .doesNotContain("无法转动");
    }

    @Test
    void handlesIndependentClausesWithoutTreatingAnyUncertainLocationAsAFact() {
        assertThat(item("面向展架右边的挡片被卡住", "展区").locationText())
                .contains("面向参照物右侧").doesNotContain("展架");
        assertThat(item("应该是面向展架右边，具体不确定", "外侧").locationText())
                .doesNotContain("面向参照物");
        assertThat(item("运行五秒指示自动灭", "西区").description()).contains("短时运行后中断");
        assertThat(item("打开后持续转动", "靠入口第一个弯").locationText()).doesNotContain("第一处");
    }

    @Test
    void neverReactivatesHistoricalSymptomsOrCopiesNamesAndCodes() {
        for (String text : new String[]{"未发现液体沿表面往下滴", "上回一碰就晃，现在已经固定好了",
                "之前一直不转，已修复", "设备没问题，完全不转弯", "定位环不再晃动", "怀疑完全不转", "不转发消息"}) {
            assertThat(item(text, "工号321").description()).doesNotContain("液体滴落", "受力晃动", "无法转动");
        }
        assertThat(item("编号2134，工号5789", "取件码 9012，服务台").locationText())
                .doesNotContain("9012", "2134", "5789", "服务台");
    }
}
