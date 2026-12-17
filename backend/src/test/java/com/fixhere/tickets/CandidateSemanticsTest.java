package com.fixhere.tickets;

import com.fixhere.ai.ReportAssistant.Candidate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class CandidateSemanticsTest {
    private Candidate candidate(String description, String location) {
        return ReportSuggestions.candidate(UUID.randomUUID(), "", description, location);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "升降窗松手后自己往下掉|西边排风柜|自行下滑|挡板",
            "展台上的透明挡板停不住|沙盘区|无法保持位置|挡板",
            "水一直是凉的|浴室花洒|水温过低|淋浴",
            "花洒一开水就越来越热|游泳馆|水温过高|淋浴",
            "洗涤槽排不走水|配餐间|排水不畅|水槽",
            "洗手池的污水会倒灌|后厨|排水倒流|水槽",
            "控制台按键弹不回原位|配电房|回位异常|控制键",
            "支撑臂的一端垂下来|阅览桌|部件垂落|连接杆",
            "这门一点缓冲都没了|阅览区|闭合冲击|门扇",
            "地上的钢板踩这头另一头就翘起来|卸货区|受力翘动|金属板",
            "展示台木板按下左边另一头抬高|展厅|受力翘动|木板",
            "旅行箱推车少了个轮子|服务站|部件缺失|轮子"
    })
    void preservesObjectAndChangeAcrossDifferentFixtures(String text, String place, String effect, String part) {
        var item = candidate(text, place);
        assertThat(item.features().faultHint()).contains(effect);
        assertThat(item.description()).contains(effect, part);
    }

    @ParameterizedTest
    @ValueSource(strings = {"防滑套已修复，脚踩上去不会转了", "已修复，再踩上去不会翘起来",
            "挡板修好了，松手不会往下滑", "按键卡住，已经修好了", "支撑臂垂下来了，已处理完",
            "排水槽修复了，复查污水没有倒灌", "玻璃一直下滑，已解决", "原来防滑套能滚动，已恢复正常"})
    void neverRevivesAResolvedSymptom(String text) {
        var item = candidate(text, "作业台");
        assertThat(item.features().faultHint()).isEmpty();
        assertThat(item.description()).doesNotContain("维修后再发", "卡滞", "受力", "下滑", "倒流");
    }

    @Test
    void onlyDescribesCurrentSymptomsAndPreservesIndependentFailures() {
        var recurring = candidate("支撑臂垂下来，已经修复，现在挡板又自己下滑了", "展台");
        assertThat(recurring.description()).contains("自行下滑", "维修后再发").doesNotContain("垂落");
        var mixed = candidate("水龙头漏水，水槽排不掉水，污水还会倒灌", "食堂后厨");
        assertThat(mixed.description()).contains("龙头漏水", "排水不畅", "排水倒流", "水槽");
    }

    @Test
    void distinguishesLandmarksFromTheBrokenObject() {
        var panel = candidate("密码按键没反应", "电梯旁的寄存柜");
        assertThat(panel.description()).contains("控制键").doesNotContain("电梯");
        assertThat(panel.locationText()).contains("电梯旁");
        var rail = candidate("扶手跟着晃", "饮水机对面");
        assertThat(rail.description()).contains("扶手").doesNotContain("饮水");
        assertThat(rail.locationText()).contains("饮水点旁");
        var path = candidate("木板踩一头另一头抬起来", "上桥前的栈道");
        assertThat(path.description()).contains("木板").doesNotContain("盖板");
        assertThat(path.locationText()).contains("栈道").doesNotContain("桥面");
        assertThat(candidate("雨水槽的接头漏水", "车棚").description().split(" ")).doesNotContain("水槽");
    }

    @Test
    void retainsOperatingConditionsOnlyAlongsideAnActiveFault() {
        assertThat(candidate("检查窗扇时松开手就自动下滑", "值班室").description())
                .contains("窗扇", "自行下滑", "松手后");
        assertThat(candidate("水往冷的方向调，水反而越来越热", "淋浴间").description())
                .contains("水温过高", "调冷后");
        assertThat(candidate("空调嗡嗡响", "门口").description()).contains("空调", "异常振动噪声");
        assertThat(candidate("按要求松手，操作正常", "设备间").description()).doesNotContain("松手后");
    }

    @Test
    void keepsOnlyUnambiguousStepIndicesWithAStairContext() {
        assertThat(candidate("爬梯第三阶的防滑套能滚动", "机械间").locationText()).contains("第3级踏步");
        for (String text : new String[]{"工号713，取件码0361", "第2级预警", "第100级",
                "第二级和第三级", "第一阶段", "第二级故障"}) {
            assertThat(candidate(text, "楼梯旁").locationText()).doesNotContain("踏步", "713", "0361");
        }
        assertThat(candidate("第3级的按键", "服务台").locationText()).isEmpty();
        assertThat(candidate("爬梯第二级和第三级", "平台").locationText()).doesNotContain("踏步");
    }
}
