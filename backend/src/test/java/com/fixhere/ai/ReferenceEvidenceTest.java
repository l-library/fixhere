package com.fixhere.ai;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceEvidenceTest {
    private final DuplicateFeatures device = new DuplicateFeatures("失灵", "星象馆设备编号TK-17");

    @ParameterizedTest
    @ValueSource(strings = {"星象馆设备编号TK19", "星象馆设备编号tk-018", "星象馆设备编号TK-11"})
    void onlyComparableCodesCanConflict(String location) {
        var other = new DuplicateFeatures("失灵", location);
        assertThat(device.conflictsWith(other)).isTrue();
        assertThat(other.conflictsWith(device)).isTrue();
        assertThat(device.comparison(other)).contains("标识不同").doesNotContain("TK", "星象");
    }

    @ParameterizedTest
    @ValueSource(strings = {"设备编号TK017", "设备编号TK10或TK19", "设备编号TK10、TK19", "设备编号TK10到12",
            "设备编号TK10旁边", "设备编号TK10附近", "设备编号TK18和TK20", "设备编号TK18（不确定）",
            "设备编号可能为TK10", "设备编号TK1360", "设备编号TK9A", "设备编号TK-10-X", "设备编号QR19",
            "设备编号TK12号楼", "座位编号TK18", "TK18", "设备编号TK19可能记错", "设备编号TK18旁的电源"})
    void unrelatedAmbiguousOrIndirectCodesCannotVeto(String location) {
        var other = new DuplicateFeatures("失灵", location);
        assertThat(device.conflictsWith(other)).as(location).isFalse();
    }

    @Test
    void aLabelAndAnIsolatedLocalCodeNeedSharedPhysicalScope() {
        var tagged = new DuplicateFeatures("不能固定", "北区三楼靠窗，贴纸PX13");
        var beside = new DuplicateFeatures("松脱", "三层北区窗边PX15");
        assertThat(tagged.conflictsWith(beside)).isTrue();
        assertThat(beside.conflictsWith(tagged)).isTrue();
        for (String other : new String[]{"三层北区窗边px013", "三楼北区窗边XP15", "北区PX15",
                "北区三楼PX15号楼", "三层北区窗边PX15旁", "三层北区疑似PX15", "三层北区PX15或PX13",
                "三层北区设备编号PX15", "三层北区PX15和16", "三层北区订单号PX15"}) {
            assertThat(tagged.conflictsWith(new DuplicateFeatures("无反应", other))).as(other).isFalse();
        }
    }

    @Test
    void distinguishCenterOfKnownOddGroupFromItsEndsOnlyWithASharedObjectAndScope() {
        var middle = new DuplicateFeatures("没响应", "二层报告厅五台打印机中间那台");
        var end = new DuplicateFeatures("没响应", "二楼报告厅右手边第一台打印机");
        assertThat(middle.conflictsWith(end)).isTrue();
        assertThat(end.conflictsWith(middle)).isTrue();
        for (String other : new String[]{"二楼报告厅右边第三台打印机", "二楼报告厅靠边打印机", "第一台打印机",
                "二楼报告厅第一台投影仪", "二楼报告厅大概第一台打印机", "二楼报告厅第一台打印机旁的设备"}) {
            assertThat(middle.conflictsWith(new DuplicateFeatures("没响应", other))).as(other).isFalse();
        }
        for (String other : new String[]{"二层报告厅两台打印机中间那台", "二楼报告厅中间那台打印机",
                "二层报告厅五台打印机不确定是不是中间那台", "二层报告厅五台打印机中间那台旁边"}) {
            assertThat(end.conflictsWith(new DuplicateFeatures("没响应", other))).as(other).isFalse();
        }
    }

    @Test
    void approximateHintsNeverProduceALocalMatch() {
        var first = new DuplicateFeatures("标签标着03，启动不了", "天象演示厅");
        var second = new DuplicateFeatures("3号，没法启动", "天象演示厅");
        assertThat(first.comparison(second)).contains("短号数值相同", "地点用词重合");
        assertThat(first.sameSpecificFaultAtSite(second)).isFalse();
        assertThat(first.comparison(new DuplicateFeatures("3号还是5号，不确定", "一层")))
                .doesNotContain("短号");
        assertThat(first.comparison(new DuplicateFeatures("取件码003", "一层"))).doesNotContain("短号");
    }

    @Test
    void aNumberDoesNotIdentifyDifferentMachinesOrAnOrderOrAPastEvent() {
        String cycle = "今天早晨临近结束时完全不转。";
        var a = new DuplicateFeatures(cycle, "二层流体实验室，8号风机");
        assertThat(a.sameLocatedSequence(new DuplicateFeatures(cycle, "二楼流体实验室，08号风机"))).isTrue();
        for (String place : new String[]{"二层流体实验室，8号电梯", "二层流体实验室，8号风机旁边",
                "二层流体实验室，工单编号8", "二层流体实验室，08号风机和9号风机",
                "二层流体实验室，8号机位旁", "二层流体实验室，8号风机或二号风机"}) {
            assertThat(a.sameLocatedSequence(new DuplicateFeatures(cycle, place))).as(place).isFalse();
        }
        for (String other : new String[]{"正常", "今天早晨临近结束时完全不转。已修复。",
                "今天早晨临近结束时完全不转。可能是8号。", "今天早晨临近结束时没有出现不转的情况",
                "昨天临近结束时完全不转。", "今天早晨临近结束时完全不转。现在正常了。",
                "昨晚已经维修过，今天早晨临近结束时完全不转的是另一台。", "另一台今天早晨临近结束时完全不转。"}) {
            assertThat(a.sameLocatedSequence(new DuplicateFeatures(other, "二层流体实验室，8号风机"))).as(other).isFalse();
        }
    }

    @Test
    void routeComparisonRequiresBothLandmarksAndAConcreteEnd() {
        var a = new DuplicateFeatures("异响", "由星象馆往礼堂走，刚过了长廊");
        var b = new DuplicateFeatures("异响", "礼堂往星象馆方向，正要进长廊");
        var c = new DuplicateFeatures("异响", "星象馆到礼堂的长廊，星象馆这一头");
        assertThat(a.comparison(b)).contains("路线同端").doesNotContain("星象", "礼堂");
        assertThat(a.comparison(c)).contains("路线异端");
        for (String place : new String[]{"礼堂往展厅走，正要进长廊", "礼堂往星象馆，中间",
                "星象馆到礼堂的长廊，好像在礼堂这一头", "礼堂往星象馆方向"}) {
            assertThat(a.comparison(new DuplicateFeatures("异响", place))).doesNotContain("路线");
        }
        assertThat(a.sameSpecificFaultAtSite(b)).isFalse();
    }

    @Test
    void aRelativeDirectionDoesNotEraseIndependentRoomAndSideEvidence() {
        var a = new DuplicateFeatures("显示画面发紫", "408教室左边的投影");
        var b = new DuplicateFeatures("投影偏色", "408教室面对前台左侧的投影");
        assertThat(a.sameSpecificFaultAtSite(b)).isTrue();
        assertThat(a.sameSpecificFaultAtSite(new DuplicateFeatures("投影偏色", "408教室背对前台左侧的投影"))).isFalse();
        assertThat(b.sameSpecificFaultAtSite(new DuplicateFeatures("投影偏色", "408教室面向后墙左侧的投影"))).isFalse();
    }

    @Test
    void frozenReadingsNeedTheSameValueUnambiguousSiteAndActiveSymptom() {
        var report = new DuplicateFeatures("屏一直停在P25。", "二层西侧古籍展台");
        var ok = new DuplicateFeatures("屏上的号码不更新，最后一个是P25。", "二楼西边古籍展台");
        assertThat(report.corroboratesUnknown(ok)).isTrue();
        assertThat(ok.corroboratesUnknown(report)).isTrue();
        for (String text : new String[]{"屏停在P26。", "屏停在P25或P26", "号码不更新，昨天修好了。",
                "显示停在P25，已恢复正常", "屏一直停在P25，隔壁的也是这样", "屏没停在P25",
                "屏幕一直没声音，最后一个是P25", "工单P25，号码不更新", "屏停在P250000，号码不更新"}) {
            assertThat(report.corroboratesUnknown(new DuplicateFeatures(text, "二楼西侧古籍展台")))
                    .as(text).isFalse();
        }
        for (String place : new String[]{"二层东边古籍展台", "一层西边古籍展台", "二层西边电器展台",
                "二楼西边古籍展台第三排", "二层古籍展台", "不确定是二楼西边古籍展台"}) {
            assertThat(report.corroboratesUnknown(new DuplicateFeatures("屏停在P25。", place))).as(place).isFalse();
        }
    }

    @Test
    void aDisplayedValueIsNotTheIdentifierOfItsDevice() {
        var one = new DuplicateFeatures("屏上的号码停在Z32", "二层西侧星图展厅，设备编号HX08");
        var same = new DuplicateFeatures("屏不更新，最后一个是Z32", "二楼西边星图展厅，设备编号hx8");
        var other = new DuplicateFeatures("屏不更新，最后一个是Z32", "二楼西边星图展厅，设备编号HX09");
        assertThat(one.corroboratesUnknown(same)).isTrue();
        assertThat(one.conflictsWith(other)).isTrue();
        assertThat(one.corroboratesUnknown(other)).isFalse();
        assertThat(one.comparison(other)).contains("标识不同").doesNotContain("Z32", "HX");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "一号指示牌|二号指示牌", "一号指示牌|展区", "三号牌旁边|二号牌附近",
            "标牌AB7|标牌QR7", "一排三个指示牌|中间那个指示牌", "前门|后门", "1号门|2号门"
    })
    void matchingDisplayValuesCannotResolveDistinctOrAmbiguousTargets(String a, String b) {
        var one = new DuplicateFeatures("屏一直停在M12", "三层东侧星图展厅，" + a);
        var other = new DuplicateFeatures("屏不更新，最后一个是M12", "三楼东边星图展厅，" + b);
        assertThat(one.corroboratesUnknown(other)).isFalse();
        assertThat(other.corroboratesUnknown(one)).isFalse();
    }

    @Test
    void aSharedDirectionDoesNotResolveTwoNumberedEntrances() {
        var one = new DuplicateFeatures("后门一松手砰地撞上门框。", "星图展厅后门1号门");
        var other = new DuplicateFeatures("支撑臂一端垂下来，必须手扶着慢慢合上。", "星图展厅后门2号门");
        assertThat(one.corroboratesUnknown(other)).isFalse();
        assertThat(one.comparison(other)).doesNotContain("闭合速度控制");
    }

    @ParameterizedTest
    @ValueSource(strings = {"恢复了。", "现在恢复了。", "后来恢复了。", "已正常。", "已经正常了。",
            "修完了，现在正常。", "修完后正常。", "问题已排除。"})
    void completedRecoveryStopsIndependentSupplementation(String resolution) {
        String location = "三楼东边星图展厅";
        var one = new DuplicateFeatures("屏一直停在M12", location);
        var done = new DuplicateFeatures("屏不更新，最后一个是M12。" + resolution, location);
        assertThat(one.corroboratesUnknown(done)).isFalse();
        assertThat(done.faultHint()).doesNotContain("显示停滞");
        String cycle = "今天临近结束时完全不转。";
        String point = location + "，3号风机";
        assertThat(new DuplicateFeatures(cycle, point)
                .sameLocatedSequence(new DuplicateFeatures(cycle + resolution, point))).isFalse();
    }

    @Test
    void recoveryMustBeAffirmativeAndStillCurrent() {
        for (String s : new String[]{"未恢复正常", "没有恢复正常", "还没恢复正常", "等修好", "请修好"}) {
            assertThat(new DuplicateFeatures("屏停在M12，" + s, "星图展厅").faultHint())
                    .as(s).contains("显示停滞").doesNotContain("曾维修恢复");
        }
        assertThat(new DuplicateFeatures("昨天屏停在M12，后来恢复了。今早屏又停在M23。", "星图展厅")
                .faultHint()).contains("显示停滞").doesNotContain("曾维修恢复");
    }

    @Test
    void ambiguousEntrancesDifferentRoomsAndUnrelatedMotionsStayUnknown() {
        var report = new DuplicateFeatures("后门一松手砰地撞上门框。", "南区星象实验室401");
        String broken = "支撑臂的一端垂下来，必须手扶着慢慢合上。";
        var ok = new DuplicateFeatures(broken, "南区星象实验室401后门");
        assertThat(report.corroboratesUnknown(ok)).isTrue();
        assertThat(ok.corroboratesUnknown(report)).isTrue();
        for (String place : new String[]{"南区星象实验室402后门", "南区星象实验室401前门", "南区光学实验室后出口",
                "南区星象实验室后门或前门", "星象实验室", "南区星象实验室第三排后门",
                "南区星象实验室，不确定是不是后门", "北区星象实验室401后门"}) {
            assertThat(report.corroboratesUnknown(new DuplicateFeatures(broken, place))).as(place).isFalse();
        }
        for (String text : new String[]{"支撑臂垂下来，但门能正常慢慢合上", broken + "已修复。",
                "支撑臂垂下来，需要手扶着打开。", "支撑臂一端垂下来，无需用手扶着慢慢合上。",
                "幕布垂下来一大截，必须手扶着慢慢合上。", "拉手卡住了，必须手扶着慢慢合上。"}) {
            assertThat(report.corroboratesUnknown(new DuplicateFeatures(text, "南区星象实验室401后门")))
                    .as(text).isFalse();
        }
    }

    @Test
    void relatedControlSymptomsAreHintsOnlyAndRequireAnUnambiguousDirection() {
        var impact = new DuplicateFeatures("后门松手后砰地撞上了门框。", "表演厅");
        var arm = new DuplicateFeatures("支撑臂的一端垂下来了，必须手扶着慢慢合上。", "表演厅后出口");
        assertThat(impact.comparison(arm)).contains("出入口方位相同", "闭合速度控制");
        assertThat(impact.sameLocatedSequence(arm)).isFalse();
        assertThat(impact.sameSpecificFaultAtSite(arm)).isFalse();
        for (String text : new String[]{"支撑臂垂下来了，但可以正常合上", "无需用手扶着慢慢关",
                "得手扶着慢慢关，已经修好了。", "需要手扶着打开"}) {
            assertThat(impact.comparison(new DuplicateFeatures(text, "表演厅后门")))
                    .as(text).doesNotContain("闭合速度控制");
        }
        assertThat(arm.comparison(new DuplicateFeatures("前门砰地撞上门框", "表演厅")))
                .doesNotContain("出入口方位相同");
        assertThat(arm.comparison(new DuplicateFeatures("记不清是前门还是后门", "表演厅")))
                .doesNotContain("出入口方位相同");
    }

    @Test
    void doNotCompareViewRelativeLeftAndRightAsAbsoluteSides() {
        var a = new DuplicateFeatures("屏幕偏色", "面向展台右手边");
        var b = new DuplicateFeatures("偏色", "背对展台左手边");
        var unrelated = new DuplicateFeatures("偏色", "面向另一面展墙左手边");
        assertThat(a.conflictsWith(b)).isFalse();
        assertThat(a.comparison(b)).contains("同参照换向同侧");
        assertThat(a.conflictsWith(unrelated)).isFalse();
        assertThat(a.comparison(unrelated)).doesNotContain("同参照");
        assertThat(a.conflictsWith(new DuplicateFeatures("偏色", "面向展台左手边"))).isTrue();
        assertThat(a.comparison(new DuplicateFeatures("偏色", "背对展台右手边"))).contains("同参照换向异侧");
    }
}
