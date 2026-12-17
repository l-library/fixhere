package com.fixhere.ai;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class LocatedFaultTest {
    private static DuplicateFeatures report(String place, String fault) {
        return new DuplicateFeatures(ReportAssistant.redact(fault), ReportAssistant.redact(place));
    }

    @Test
    void comparesTravelEndpointsWithoutExposingNames() {
        var first = report("从美术馆往体育馆走，刚上木桥", "桥头第三块木板踩上去就晃");
        var opposite = report("体育馆出来往美术馆方向上桥第３块板", "有松动");
        var same = report("从美术馆往体育馆方向上桥第3块板", "松动");
        var next = report("从美术馆往体育馆方向上桥第4块板", "松动");
        assertThat(first.conflictsWith(opposite)).isTrue();
        assertThat(opposite.conflictsWith(first)).isTrue();
        assertThat(first.conflictsWith(same)).isFalse();
        assertThat(first.conflictsWith(next)).isTrue();
        assertThat(first.placeHint()).contains("上桥起数第3块板").doesNotContain("美术馆", "体育馆");
    }

    @ParameterizedTest
    @ValueSource(strings = {"体育馆出来往美术馆方向上桥", "体育馆出来往美术馆方向上桥第二块和第三块木板",
            "从体育馆往展览馆方向上桥第二块板", "体育馆出来往美术馆方向上桥第二块板，桥只有三块木板",
            "体育馆出来往美术馆方向上桥第二块板没有坏，坏的是栏杆", "体育馆出来往美术馆方向上桥倒数第二块板",
            "体育馆出来往美术馆方向上桥第二块板，记不清了", "从体育馆往美术馆走，桥中间第二块板"})
    void unknownOriginAmbiguousCountAndMiddleCannotVeto(String location) {
        var a = report("从美术馆往体育馆走，刚上木桥", "第二块木板松动");
        var b = report(location, "有异响");
        assertThat(a.conflictsWith(b) || b.conflictsWith(a)).isFalse();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "东楼梯旁男卫生间，门口数第3格|不自动冲水，按键能冲|东侧男厕所进门第三间|感应失效，手动按才出水|true",
            "东侧男卫生间进门第3格|不自动冲水，按键能冲|东侧女卫生间进门第三间|感应失效，手动按才出水|false",
            "东侧男卫生间进门第3格|不自动冲水，按键能冲|东侧男卫生间倒数第三格|感应失效，手动按才出水|false",
            "东侧男卫生间进门第3格|不自动冲水，按键能冲|东侧男厕所进门第三格|一直冲水|false",
            "东侧男卫生间进门第3格|不自动冲水，按键能冲|东侧男厕所进门第三格|不自动冲水，按键也不能冲|false",
            "北窗第4排11与12座|共用地插间歇断电|北窗第四排12座|对面11座和这里同时断电|true",
            "北窗第4排11与12座|共用地插间歇断电|北窗第四排12座|对面13座和这里同时断电|false",
            "北窗第4排11与12座|共用地插间歇断电|北窗第四排12座|突然没电|false",
            "教室503靠窗前门|闭门器缓冲失效|503靠窗前出口|关得特别快|true",
            "理科楼教室503靠窗前门|缓冲失效|文科楼教室503靠窗前门|关得特别快|false",
            "教室503靠窗前门|缓冲失效|503靠窗后门|关得特别快|false",
            "教室503靠窗前门|缓冲失效|503靠窗前门|门没有关得很快，门板掉漆|false",
            "教室503靠窗前门|缓冲失效|五楼大教室靠窗前门|关得特别快|false",
            "东晒台正对门的晾衣架|靠里那根一端下沉|东晒台正对入口的晾衣架|内侧那根歪了|true",
            "北晒台正对门的晾衣架|靠外那根一端下沉|北侧晾衣台进门正对双杆架|外面那根歪了|true",
            "北晒台正对门的晾衣架|靠外那根一端下沉|北侧晾衣台进门正对双杆架|外面那根歪了，里面那根正常升降|true",
            "北晒台正对门的晾衣架|靠外那根一端下沉|北侧晾衣台进门正对双杆架|外面那根正常升降，里面那根歪了|false",
            "北晒台正对门的晾衣架|靠外那根一端下沉|北晒台正对入口的晾衣架|内侧那根歪了|false",
            "终点弯道消防栓旁|沟盖踩一头另一头翘起来|终点线转弯处消火栓旁|钢板一踩就抬起来|true",
            "终点弯道第一道内侧消防栓旁|沟盖踩一头另一头翘起来|终点弯道第八道外侧消防栓旁|井盖按一头另一头翘起来|false",
            "终点弯道内圈消防栓旁|沟盖踩一头另一头翘起来|终点弯道外侧消防栓旁|井盖按一头另一头翘起来|false",
            "终点弯道消防栓旁|沟盖踩一头另一头翘起来|终点弯道消防栓旁|井盖正常，栏杆按一头另一头翘起来|false"
    })
    void needsBothPositionAndCurrentSymptom(String a, String x, String b, String y, boolean expected) {
        var first = report(a, x);
        var second = report(b, y);
        assertThat(first.sameSpecificFaultAtSite(second)).isEqualTo(expected);
        assertThat(second.sameSpecificFaultAtSite(first)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"打印纸右边的黑线已经消失，托盘坏了", "打印机右边面板有黑线",
            "纸的左边有一道竖线", "纸上右边有黑线，机器编号05", "纸上右边有黑线，贴着8的打印机",
            "纸上右边有黑线，已修复", "纸上右边可能有黑线", "纸上右边有黑线，隔壁那台也有"})
    void neverInfersAPrinterFromADifferentOrUncertainObservation(String text) {
        var first = report("南侧文印中心靠窗7号机", "打印纸上右边一道竖线");
        assertThat(first.sameSpecificFaultAtSite(report("南侧文印中心窗边那台", text))).isFalse();
    }
}
