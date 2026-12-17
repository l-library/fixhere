package com.fixhere.ai;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class EquipmentEvidenceTest {
    private static DuplicateFeatures features(String description, String place) {
        return new DuplicateFeatures(ReportAssistant.redact(description), ReportAssistant.redact(place));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "东区复印点０１８号机|东区复印点十八号机|false",
            "实验室终端编号：026|实验室27号终端|true",
            "服务台机器编号07|服务台七号机|false",
            "机房打印机03号|机房打印机编号五|true",
            "贴着8的滚筒洗衣机|八号烘干机|true",
            "贴着8的滚筒洗衣机|八号洗衣机|false",
            "南侧第十四台，编号007|南侧8号机|true",
            "14座和15座共用的插座|15座脚边|false",
            "14座和15座共用的插座|16与17座共用的插座|true",
            "女卫生间从门口数第三格|女卫生间进门第二间|true",
            "卫生间从门口数第三格|卫生间倒数第二间|false",
            "教室501，靠右投影|502阶梯教室右侧投影仪|true",
            "演播厅东头的音箱|演播厅西侧的音箱|true"
    })
    void comparesOnlyLikeCoordinates(String a, String b, boolean expected) {
        var left = features("", a);
        var right = features("", b);
        assertThat(left.conflictsWith(right)).isEqualTo(expected);
        assertThat(right.conflictsWith(left)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"3号机旁边那台", "3号机和4号机", "3号机或4号机", "大概3号机", "不确定是3号机",
            "贴着0的洗衣机", "3号机房", "编号12345", "03号楼", "第3台", "设备编号12345", "A031号机",
            "手机编号321", "取件码 4812", "叫号A037", "工号 1234", "3、4号机", "3号机和4号",
            "6月3号机", "3号机附近", "座位号不确定"})
    void ambiguousOrUntypedDigitsAreNotDeviceNumbers(String location) {
        var asset = features("印件上有黑道", location);
        assertThat(asset.placeHint()).doesNotContain("号机", "机0号", "4812", "037", "123", "321");
        assertThat(asset.conflictsWith(features("", "9号机"))).isFalse();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "实训台|操作面板有时没反应，等几分钟又能用|操作无响应|间歇出现",
            "展示屏|显示停在原来的内容不动|显示停滞|显示屏",
            "机房|打印机修好了，现在又有黑线，纸张一直不干净|输出条纹|维修后再发",
            "教室左侧|投影修好后，画面又偏色|显示偏色|维修后再发",
            "教室左侧|投影已修复，画面再次偏色|显示偏色|维修后再发",
            "实验室空调|之前已经修好了，现在不制冷|制冷异常|维修后再发",
            "实验室|请修复这块显示屏，画面颜色失真|显示偏色|显示屏",
            "工作台|电源时不时断电，尚未修复|供电中断|间歇出现",
            "自助设备|读卡器有时候识别不了|识别失败|读卡器",
            "西侧吊架|手柄一直空转，夹具没有升起来|传动空转|手柄"
    })
    void separatesSymptomsAndTimeCourse(String place, String text, String signal, String context) {
        var item = features(text, place);
        assertThat(item.faultHint()).contains(signal);
        assertThat(item.contextHint()).contains(context);
    }

    @ParameterizedTest
    @ValueSource(strings = {"纸上没有任何黑线", "纸张无明显黑道", "纸上看不到条纹", "原来纸上有黑道，已经修好了",
            "纸上曾经有黑线", "复印纸曾有黑线，已修复，今天复查没有再出现黑线", "没有出现过竖杠"})
    void deniedOrRestoredPrintFaultIsNotActive(String text) {
        var item = features(text, "文印室6号机");
        assertThat(item.faultHint()).doesNotContain("条纹");
        assertThat(item.contextHint()).doesNotContain("维修后再发");
        assertThat(item.sameSpecificFaultAtSite(features("纸上有黑道", "文印室6号机"))).isFalse();
    }

    @Test
    void negativeFollowupDoesNotIndicateRecurrence() {
        var item = features("扶手曾经晃动，前天固定好了，今天复查也没晃。", "教学区北门入口");
        assertThat(item.contextHint()).contains("曾维修恢复").doesNotContain("维修后再发");
        assertThat(item.faultHint()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "纸上有黑道|文印中心6号机|复印有条纹|文印中心０６号机|true",
            "纸上有黑道|文印中心6号机|复印有条纹|文印中心7号机|false",
            "纸上有黑线|文印中心6号机|卡纸|文印中心6号机|false",
            "纸上有黑线|文印中心6号机|隔壁2号机打印有黑线|文印中心6号机|false",
            "纸上有黑线|文印中心6号机|纸张有黑线，修好后又有黑线|文印中心6号机|false",
            "纸上有黑道|6号机|复印有条纹|6号机|false",
            "纸上有黑道|北文印点6号机|复印有条纹|南文印点6号机|false",
            "纸上有黑线|文印中心靠窗6号机|纸面出现黑道|文印中心靠过道6号机|false",
            "终端没反应|实训台6号机|终端没反应|实训台6号机|false",
            "屏幕偏色|507教室左侧显示器|画面发绿|教室507，左边的显示器|true",
            "屏幕偏色|507教室左侧显示器|画面发绿|507教室右侧显示器|false",
            "屏幕偏色|507教室左侧显示器|投影偏色|507教室左侧投影仪|false",
            "屏幕偏色|理科楼507教室左侧显示器|画面发绿|工科楼507教室左侧显示器|false",
            "屏幕偏色|507教室左侧显示器|画面发绿|507教室左侧两台显示器|false"
    })
    void supplementsRequireASpecificSiteAndCurrentFailure(String text, String here, String old, String there,
                                                        boolean expected) {
        var a = features(text, here);
        var b = features(old, there);
        assertThat(a.sameSpecificFaultAtSite(b)).isEqualTo(expected);
        assertThat(b.sameSpecificFaultAtSite(a)).isEqualTo(expected);
    }
}
