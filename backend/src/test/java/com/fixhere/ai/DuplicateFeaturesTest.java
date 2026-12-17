package com.fixhere.ai;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.assertThat;

class DuplicateFeaturesTest {
    @Test
    void tentativeLocationDoesNotEstablishAgreementOrConflict() {
        var uncertain = features("持续异响", "楼层不确定，可能是三楼");
        var second = features("持续异响", "二楼");
        assertThat(uncertain.conflictsWith(second) || second.conflictsWith(uncertain)).isFalse();
        assertThat(uncertain.sameSpecificFaultAtSite(second)).isFalse();
        assertThat(features("持续异响", "三楼").conflictsWith(second)).isTrue();
    }

    private static DuplicateFeatures features(String description, String location) {
        return new DuplicateFeatures(ReportAssistant.redact(description), ReportAssistant.redact(location));
    }

    @ParameterizedTest
    @ValueSource(strings = {"第５号路灯", "五号路灯杆", "05号灯杆", "灯杆五号", "路灯杆编号05号",
            "第 005 号 路灯", "路灯 5 号", "灯杆第5号", "灯杆编号：005", "路灯编号为5",
            "第〇五号路灯", "灯杆零五号", "第五号路灯（灯杆05号）", "路灯杆5号，工号1234"})
    void comparesOnlyNormalizedLampNumbers(String where) {
        var item = features("玻璃罩缺了一块", where);
        var same = features("灯罩破损", "园艺室外路灯杆05号");
        var different = features("灯罩破损", "园艺室外6号路灯");
        assertThat(item.placeHint()).isEqualTo("灯杆5号");
        assertThat(item.conflictsWith(same) || same.conflictsWith(item)).isFalse();
        assertThat(item.conflictsWith(different) && different.conflictsWith(item)).isTrue();
        assertThat(item.sameSpecificFaultAtSite(same)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"5号楼路灯", "灯杆5号楼前", "第5盏路灯", "5号教室门口的灯", "路灯旁工号555",
            "第1055号路灯", "灯杆编号1055", "A05号路灯", "灯杆5B号", "0号路灯", "灯杆000号",
            "十二月五号路灯", "12月5号路灯", "灯杆05号和灯杆06号", "第5号路灯杆6号",
            "5号或6号路灯", "第5、6号路灯", "灯杆5号和6号", "灯杆05号至06号", "灯杆05号附近",
            "可能是第5号路灯", "不确定是几号，好像是灯杆5号", "不是第5号路灯", "5号路灯吗",
            "灯杆 5 号 和 6 号", "第 5、 6 号路灯", "5号路灯和第6号灯杆", "灯杆05号至第06号",
            "5号路灯和第6号", "五号灯杆、六号", "路灯杆5号及6号"})
    void uncertainOrUnrelatedNumbersDoNotVetoAMatch(String where) {
        var item = features("灯罩破损", where);
        var another = features("灯罩破损", "灯杆19号");
        assertThat(item.placeHint()).doesNotContain("灯杆");
        assertThat(item.conflictsWith(another) || another.conflictsWith(item)).isFalse();
    }

    @Test
    void poleNumbersMayComeFromEitherFieldButNotAcrossFields() {
        assertThat(features("第十二号路灯的灯罩碎了", "园艺室外").placeHint()).isEqualTo("灯杆12号");
        assertThat(features("灯杆十二号", "园艺室外第012号路灯").placeHint()).isEqualTo("灯杆12号");
        assertThat(features("第6号路灯", "园艺室外路灯杆05号").placeHint()).doesNotContain("灯杆");
        assertThat(features("路灯的灯罩碎了", "园艺室外第5号").placeHint()).doesNotContain("灯杆");
        assertThat(features("5号楼外壳开裂", "园艺室外路灯杆").placeHint()).doesNotContain("灯杆");
    }

    @Test
    void labeledPoleIdsAreNotAlsoRoomNumbers() {
        var room = features("灯罩破损", "105教室门外第5号路灯");
        var same = features("玻璃罩碎了", "灯杆编号005");
        var otherRoom = features("灯罩破损", "103教室门外灯杆5号");
        assertThat(room.conflictsWith(same) || same.conflictsWith(room)).isFalse();
        assertThat(room.conflictsWith(otherRoom) && otherRoom.conflictsWith(room)).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "灯杆5号与6号|路灯关不掉，外壳完好",
            "园艺室外第5号路灯|6号路灯的灯罩完好",
            "园艺室外第5号路灯|旁边那盏灯的灯罩完好",
            "园艺室外第5号路灯|另一盏路灯关不掉，外壳完好",
            "园艺室外第5号路灯|路灯关不了，并非灯具外壳完好",
            "园艺室外第5号路灯|不是这盏灯的灯罩完好",
            "园艺室外第5号路灯|路灯无法关闭，空调不制冷，外壳完好"
    })
    void neverAssignsAnotherFixturesIntactCoverToThisLamp(String where, String text) {
        var report = features("灯罩缺了一角", "园艺室外5号路灯");
        var candidate = features(text, where);
        assertThat(report.conflictsWith(candidate) || candidate.conflictsWith(report)).isFalse();
        assertThat(candidate.faultHint()).doesNotContain("灯罩完好", "外壳完好");
    }

    @ParameterizedTest
    @ValueSource(strings = {"灯罩掉了一角，夜里能正常发光。", "玻璃罩缺了一块", "这盏灯的透明罩边沿碎了",
            "灯罩破了", "路灯的玻璃罩开裂", "灯罩裂了一条缝", "灯罩有裂纹", "灯罩边缘破损", "透明灯罩掉了",
            "灯罩裂了", "玻璃罩碎了一角", "灯罩缺一块", "透明罩的边缘裂开了"})
    void distinguishesBrokenLampCoversFromAnIntactLampThatCannotTurnOff(String description) {
        var broken = features(description, "广场第17号路灯");
        var intact = features("通宵亮着关不了，外壳完好。", "广场灯杆十七号");
        var similar = features("玻璃罩缺了一角", "广场路灯17号");
        assertThat(broken.faultHint()).contains("灯罩破损");
        assertThat(intact.faultHint()).contains("照明无法关闭", "外壳完好").doesNotContain("灯罩破损");
        assertThat(broken.conflictsWith(intact) && intact.conflictsWith(broken)).isTrue();
        assertThat(broken.conflictsWith(similar) || similar.conflictsWith(broken)).isFalse();
        assertThat(broken.sameSpecificFaultAtSite(similar)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"灯罩完好", "灯罩没有破损", "玻璃罩完好无损", "灯罩未破损", "路灯关不掉，透明罩完整",
            "外壳完好，路灯关不掉", "一直亮着，关不了，灯具的外壳完好"})
    void recognizesAnExplicitlyIntactLampCover(String description) {
        var broken = features("灯罩裂开了", "灯杆17号");
        var intact = features(description, "灯杆17号");
        assertThat(broken.conflictsWith(intact) && intact.conflictsWith(broken)).isTrue();
        assertThat(intact.faultHint()).doesNotContain("灯罩破损");
    }

    @ParameterizedTest
    @ValueSource(strings = {"夜里能正常发光", "灯一直亮着", "一直亮着关不掉", "外壳完好", "灯罩没有完全破损",
            "通宵亮着关不了，开关外壳完好", "外壳完好，水龙头关不了", "路灯关不掉，隔壁的灯罩完好",
            "灯罩完好吗", "并非灯罩完好", "不是灯罩没有破损", "以前灯罩完好", "灯罩可能完好",
            "灯罩破损，但灯罩完好", "灯罩破损，外壳完好，路灯一直亮着关不掉", "灯罩破损，灯也关不掉"})
    void ambiguousOrUnrelatedLampStatementsCannotRuleOutABrokenCover(String description) {
        var report = features("灯罩掉了一角", "灯杆17号");
        var candidate = features(description, "灯杆17号");
        assertThat(report.conflictsWith(candidate) || candidate.conflictsWith(report)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"灯罩没有裂缝", "灯罩不是破损", "怀疑灯罩破损", "灯罩碎了吗", "灯罩破损？",
            "灯罩破损，已修复", "以前灯罩破损", "灯罩破损已经修好了", "灯罩没掉", "灯罩没有破损"})
    void doesNotPromoteUnconfirmedOrHistoricalLampDamage(String description) {
        var item = features(description, "灯杆17号");
        assertThat(item.faultHint()).doesNotContain("灯罩破损");
        assertThat(item.conflictsWith(features("灯罩完好", "灯杆17号"))).isFalse();
    }

    @Test
    void glassCoversAndSwitchesRequireLightingContext() {
        assertThat(features("玻璃罩缺了一块", "园艺室外展柜").faultHint()).doesNotContain("灯罩");
        assertThat(features("一直亮着关不了，外壳完好", "园艺室外显示器").faultHint()).doesNotContain("照明", "灯罩");
        var lamp = features("灯罩掉了一角，夜里能正常发光", "灯杆12号");
        assertThat(lamp.conflictsWith(features("灯关不掉", "灯杆12号"))).isFalse();
        assertThat(lamp.conflictsWith(features("灯罩碎了，灯也关不掉", "灯杆12号"))).isFalse();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "灯杆０７号|路灯杆七号|false",
            "路灯杆编号09号|路灯杆十号|true",
            "灯杆07号和灯杆08号|灯杆09号|false",
            "路灯旁工号1234|灯杆09号|false",
            "第十一排|第11排|false",
            "第十二排|第三排|true",
            "第六排|末排|false",
            "首排|末排|true",
            "从前数第二排靠窗座椅|从后数第三排靠窗座椅|false",
            "从前向后数第二排|从后往前数第三排|false",
            "从前往后数第二排|从前数第三排|true",
            "倒数第二排|第三排|false",
            "从后数第二排|倒数第三排|true",
            "从后数第一排|最后一排|false",
            "从前数第二排|前起第２排|false",
            "从前数第二排或从后数第二排|从前数第三排|false",
            "从北往南数第二排靠窗座椅|从南往北数第三排靠窗座椅|false",
            "从北往南数，第二排靠窗座椅|从南往北数，第三排靠窗座椅|false",
            "第二排（从前数）靠窗座椅|第三排（从后数）靠窗座椅|false",
            "从北往南数，第二排|第三排（从北数）|true",
            "从后数：第２排|第三排 (倒数)|true",
            "从门口往南数，第二排|从南数第三排|false",
            "第二排（从讲台数）|第三排|false",
            "从前数第二排（从后数）|从前数第三排|false",
            "第二排（靠窗）|第三排|true",
            "自西向东数第二排|从东向西数第三排|false",
            "从北往南数第二排|北侧起第三排|true",
            "由东向西数第二排|从东数第三排|true",
            "从讲台数第二排|从过道数第三排|false",
            "从门口往南数第二排|从南数第三排|false",
            "从讲台数第二排或第二排|第三排|false",
            "讲台起第三排|第二排|false",
            "从北往南第二排|从南往北第三排|false",
            "从北往南第二排|北起第三排|true",
            "自习室第二排|自习室第三排|true",
            "由讲台往后数第二排|从后数第三排|false",
            "从左数第三个|左起第二个|true",
            "从左数第二个|从右数第三个|false",
            "从东往西数第二个|东起第三个|true",
            "从东往西数第二个|从西数第三个|false",
            "从门口往南数第二个|南起第三个|false",
            "从东侧开始数第二排|从西面开始数第三排|false",
            "从右边数第二个|左侧起第三个|false",
            "从北面往南数第二个|南侧起第三个|false",
            "从东面往西边数第二个|东起第2个|false",
            "地下一层|1楼|true",
            "负二楼|地下2层|false",
            "从西门至东门|北门内侧|false",
            "一楼左手边|一层靠右|true",
            "二楼东区|二层西区|true",
            "三楼302教室门口|三层320教室门口|true",
            "从左数第二张桌子|从左数第三盏灯|false",
            "从左数第二个|洗手间|false"
    })
    void rejectsOnlyComparableUnambiguousPositions(String place, String otherPlace, boolean conflict) {
        var left = features("", place);
        var right = features("", otherPlace);
        assertThat(left.conflictsWith(right)).isEqualTo(conflict);
        assertThat(right.conflictsWith(left)).isEqualTo(conflict);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "更衣室入口吹风机|靠左那台不加热|靠右那台不加热",
            "教室外饮水机|三楼冷水口不出水|四楼冷水口不出水",
            "室内球场吹风机|1号吹风机不加热|2号吹风机不加热",
            "通道照明|第三盏射灯灯架歪了|第二盏射灯灯架歪了",
            "监控室玻璃门|推门时有摩擦声|开门时没有摩擦声",
            "办公区东门玻璃门|门有异响|之前有异响，现在开关正常了",
            "阅览区外饮水机|冷水按钮没水|冷水口没水，后来故障已解决",
            "自习室角落|天花板在渗水|天花板没有水渍",
            "讲解室角落|天花板上有水渍|天花板没有水滴落",
            "女更衣室门口左侧吹风机|热风档只有冷风|热风功能正常，曾经不加热",
            "活动站门外饮水机|冷水口不出水|热水正常冷水口出水正常",
            "前台旁饮水机|冷水按钮没水|冷水按键没水，热水也不出水",
            "西边厨房|软管渗水|弯管漏水",
            "体育馆吹风机|不加热|不加热，二楼或者三楼那台",
            "活动室的玻璃门|开门时吱吱响|门有异响，同时无法关闭",
            "楼下|吹风机只吹冷风|吹风机没有热风",
            "图书馆|推开玻璃门有异响|玻璃门的合页有摩擦声",
            "体育馆|吹风机不加热|吹风机没有热风",
            "楼梯间附近|吹风机不加热|吹风机没有热风",
            "实训室外侧饮水机|冷水按钮没水|之前修好，现在冷水口又不出水",
            "教研室角落|天花板滴水|天花板没漏水，是窗框往下滴",
            "门厅左侧玻璃门|开门有异响|门框没有异响，是风扇有噪音",
            "前厅玻璃门|开门时有异响|玻璃门旁边的空调噪音很大",
            "展柜左侧射灯|灯架歪了|东起第一盏和东起第二盏灯架歪了",
            "前厅右侧玻璃门|开门有噪音|开门有噪音吗？",
            "自习室角落|天花板漏水|天花板渗水，修好后又漏了",
            "地下一层储物柜区|东起第三个柜门打不开|从东起第3个柜门打不开，还是第二个记不清了"
    })
    void cannotInferASharedFixtureOrCurrentFailureFromCommonWords(String place, String description, String other) {
        var left = features(description, place);
        var right = features(other, place);
        assertThat(left.sameSpecificFaultAtSite(right)).isFalse();
        assertThat(right.sameSpecificFaultAtSite(left)).isFalse();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "二层东门饮水机|冷水口不出水|热水口不出水",
            "前台饮水机|冷水按钮没水|冷水能接热水不出水",
            "服务台玻璃门|开门有摩擦声|推门时没有摩擦声，关不上",
            "资料室空调|制冷正常，风扇有噪音|制冷不行但是没有异响，请联系小张",
            "一楼展柜上方的灯|这盏灯没在闪，灯架歪了|一直闪烁，灯架正常"
    })
    void definiteConflictsAreIndependentOfCandidateOrder(String place, String description, String other) {
        var left = features(description, place);
        var right = features(other, place);
        assertThat(left.conflictsWith(right)).isTrue();
        assertThat(right.conflictsWith(left)).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "报告厅共七排，第三排靠过道|报告厅从后数第五排临走道",
            "音乐厅10排座位，第4排临过道|音乐厅倒数第七排靠走道",
            "礼堂共有十二排座椅，从前数第四排过道旁|礼堂第九排（从后数）临走道",
            "东看台共八排，从南往北第六排靠过道|东看台第三排（从北往南数）临过道",
            "剧场共8排从后数第3排靠走道|剧场从前数第6排靠过道",
            "礼堂第五排靠过道|礼堂第５排临走道",
            "大教室共九排，末排靠走道|大教室从后数第一排靠过道"
    })
    void identicalSeatLocationsNeedTheSameSectionAndAisle(String here, String there) {
        var a = features("座椅翻板放下去自己弹回来", here);
        var b = features("坐板压不住，一松手就往上翘", there);
        assertThat(a.sameSpecificFaultAtSite(b)).isTrue();
        assertThat(b.sameSpecificFaultAtSite(a)).isTrue();
        assertThat(a.conflictsWith(b) || b.conflictsWith(a)).isFalse();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "大礼堂第三排靠过道|大礼堂从后数第四排临走道",
            "大礼堂第三排靠过道|大礼堂从讲台数第三排临走道",
            "大礼堂第六排座位，第三排靠过道|大礼堂倒数第四排临走道",
            "大礼堂共6排，第三排靠过道|小礼堂从后数第4排临走道",
            "大礼堂共6排，第三排靠过道|大礼堂共7排，从后数第4排临走道",
            "大礼堂共6排或7排，第三排靠过道|大礼堂倒数第4排临走道",
            "大礼堂共6排，第三排靠过道|大礼堂倒数第3排临走道",
            "大礼堂共6排，第三排靠过道|大礼堂倒数第4排靠窗",
            "大礼堂共6排，第三排靠过道|大礼堂倒数第4排",
            "大礼堂共6排，第三排靠过道|大礼堂倒数第4排左侧靠走道",
            "大礼堂共6排，第三排|大礼堂倒数第4排",
            "大礼堂共6排，第三排靠过道|大礼堂从北往南数第4排临走道",
            "大礼堂共6排，第三排靠过道|大礼堂从后数第4排临走道第5座",
            "大礼堂共6排，第三排靠过道|大礼堂从后数第4排临走道或第2排",
            "大礼堂共6排，第三排或第五排靠过道|大礼堂倒数第4排靠走道",
            "大礼堂共6排，第0排靠过道|大礼堂倒数第7排临走道",
            "大礼堂共6排，第7排靠过道|大礼堂倒数第0排临走道",
            "大礼堂大约六排座位，第三排靠过道|大礼堂倒数第四排临走道",
            "大礼堂共6排左右，第三排靠过道|大礼堂倒数第四排临走道",
            "大礼堂六排座位，第三排靠过道|大礼堂倒数第四排靠走道第2把",
            "大礼堂共三排，首排靠走道|大礼堂从后数第二排靠走道",
            "大礼堂七排座位第六排靠过道|大礼堂倒数第二排内侧",
            "大礼堂从前数第二排靠过道|大礼堂从后数第三排临走道",
            "第三排靠过道|第三排靠过道"
    })
    void doesNotInferASeatFromMissingContradictoryOrUnrelatedDetails(String here, String there) {
        var left = features("座椅翻板放下后一直回弹", here);
        var right = features("坐板不停回弹", there);
        assertThat(left.sameSpecificFaultAtSite(right)).isFalse();
        assertThat(right.sameSpecificFaultAtSite(left)).isFalse();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "座板没有回弹，椅背裂了|true",
            "翻板正常，靠背破损|true",
            "座椅翻板不会自己弹回来|true",
            "坐板已修好，椅背裂开了|false",
            "翻板回弹，已恢复正常|false",
            "座板可能一直回弹|false",
            "翻板放下去自己弹回来，旁边的座板也坏了|false",
            "座位支架松动，坐着晃|false",
            "桌面翻板松动|false",
            "座板回弹，是另一个座位|false"
    })
    void seatAndBackrestFaultsRemainDistinct(String other, boolean conflict) {
        var left = features("座椅翻板一直回弹", "阶梯厅共6排，第三排靠过道");
        var right = features(other, "阶梯厅从后数第四排临走道");
        assertThat(left.sameSpecificFaultAtSite(right)).isFalse();
        assertThat(left.conflictsWith(right)).isEqualTo(conflict);
    }

    @ParameterizedTest
    @ValueSource(strings = {"座板回弹正常", "坐板回弹很顺畅，扶手松了", "座板回弹功能正常",
            "座板无法回弹", "座板弹不回来", "坐板放下后不会弹回", "座板回弹失效", "桌面翻板不停回弹",
            "翻板桌松手后弹回", "座椅靠背回弹", "座位旁边的门会自动弹回", "座板有污渍，窗户松手就往上翘",
            "座板上有划痕，椅背回弹", "座位上的桌板不停回弹"})
    void neverLabelsNormalOppositeOrUnrelatedMovementAsAReboundingSeat(String description) {
        var left = features("座椅翻板自己弹回来", "阶梯厅从后数第四排临走道");
        var other = features(description, "阶梯厅六排座位，第三排靠过道");
        assertThat(other.faultHint()).doesNotContain("座板回弹");
        assertThat(left.sameSpecificFaultAtSite(other)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"两把座板都在回弹", "两个座椅的翻板自动弹回", "座板自己弹回来，隔壁教室共6排",
            "翻板回弹，座号是12", "座板回弹，可能还有一把"})
    void noSeatSupplementWhenAnotherBlockOrSeatIsMentioned(String description) {
        var left = features("座椅翻板自己弹回来", "阶梯厅从后数第四排临走道");
        var other = features(description, "阶梯厅六排座位，第三排靠过道");
        assertThat(left.sameSpecificFaultAtSite(other)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"椅子底座发松，坐着摇晃", "座椅下面连接地面的螺丝松了", "座椅支架不稳",
            "座椅与地面连接的螺栓松动", "排椅底座的固定螺钉松了", "座椅底部固定螺丝有点松动",
            "椅子的支脚松了", "座椅地脚螺栓松了", "座椅的底架晃动", "椅腿松动",
            "座椅下方连接地面的固定螺丝松了", "座椅底下与地面连接的螺栓有些松动", "椅子底座的螺栓松脱了"})
    void matchesOnlyClearlyIdentifiedSeatSupports(String description) {
        var report = features("座椅支架松动，坐着前后晃", "东看台共十排，从南往北第7排最右边");
        var item = features(description, "东看台第4排（从北往南数）右端");
        assertThat(item.faultHint()).contains("座椅支架松动");
        assertThat(report.sameSpecificFaultAtSite(item)).isTrue();
        assertThat(item.sameSpecificFaultAtSite(report)).isTrue();
        assertThat(report.conflictsWith(item) || item.conflictsWith(report)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"靠背有划痕，支架很稳", "座椅底座牢固，椅背有一道刮痕", "座椅的支架没有松动",
            "椅子底架稳固", "座椅底座的固定螺丝没松", "排椅地脚螺栓很牢固", "椅背开裂，支架很稳固",
            "座椅支架很稳定，但靠背被划伤", "靠背有一道划痕，支架很牢"})
    void explicitlyStableSeatSupportVetoesAnIncorrectHit(String description) {
        var loose = features("座椅底座松了", "体育馆第三排左端");
        var steady = features(description, "体育馆第三排左端");
        assertThat(steady.faultHint()).contains("座椅支架稳固").doesNotContain("松动");
        assertThat(loose.sameSpecificFaultAtSite(steady)).isFalse();
        assertThat(loose.conflictsWith(steady)).isTrue();
        assertThat(steady.conflictsWith(loose)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"座椅旁边的灯架松动", "座椅靠背固定螺丝松了", "座椅下方的插座螺丝松了",
            "椅子扶手的螺丝松动", "座椅旁的显示器支架松了", "靠背的支架松动", "靠背有划痕，屏幕支架稳固",
            "桌子底座发松", "座椅只是坐着晃", "椅背有划痕", "座板松动", "座椅支架不再松动",
            "可能是座椅支架松动", "座椅底座松动，已修复", "之前椅子底座松了", "座椅支架很稳吗？",
            "座椅支架并不稳固", "椅子支架可能很稳", "支架很稳", "螺丝松了", "支架松动",
            "座椅支架松动吗", "座椅支架松动？", "座椅支架没松动吗", "座椅支架很稳固吗", "椅子底座不稳定吗",
            "靠背有划痕，旁边的座椅支架很稳", "另一把座椅支架松动", "椅背有划痕，另一张椅子底座很稳",
            "并非座椅支架很稳", "座椅支架稳定性差", "座椅支架不松手就不晃", "椅子底座松动已修好"})
    void unrelatedPartsAndUncertainDescriptionsCannotDecideSeatSupport(String description) {
        var loose = features("座椅支架松了", "南看台第二排左端");
        var candidate = features(description, "南看台第二排左端");
        assertThat(candidate.faultHint()).doesNotContain("座椅支架松动", "座椅支架稳固");
        assertThat(loose.sameSpecificFaultAtSite(candidate) || candidate.sameSpecificFaultAtSite(loose)).isFalse();
        assertThat(loose.conflictsWith(candidate) || candidate.conflictsWith(loose)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"北看台从北数第四排左侧", "北看台从北数第三排右端", "南看台从北数第三排左端",
            "北看台从北数第三排", "北看台从前数第三排左端", "北看台从北数第三排左端第5座",
            "北看台共九排，从北数第三排左端", "北看台第三排左端", "北看台从北数第三排或第四排左端"})
    void seatSupportNeedsASingleConsistentSectionRowAndEdge(String location) {
        var report = features("座椅支架松动", "北看台共八排，从南往北第六排最左边");
        var item = features("座椅底座发松", location);
        assertThat(report.sameSpecificFaultAtSite(item) || item.sameSpecificFaultAtSite(report)).isFalse();
    }

    @Test
    void separateSeatProblemsAreNotCombinedAndConflictingClaimsStayUncertain() {
        var loose = features("座椅支架松动", "南看台第三排左端");
        var mixed = features("座椅支架松动，靠背有划痕", "南看台第三排左端");
        var contradictory = features("座椅支架松动，但支架很稳", "南看台第三排左端");
        assertThat(mixed.faultHint()).contains("座椅支架松动", "椅背划痕");
        assertThat(loose.sameSpecificFaultAtSite(mixed)).isFalse();
        assertThat(contradictory.faultHint()).doesNotContain("座椅支架");
        assertThat(loose.sameSpecificFaultAtSite(contradictory) || loose.conflictsWith(contradictory)).isFalse();
        assertThat(features("靠背没有划痕，支架很稳", "").faultHint()).doesNotContain("椅背划痕");
    }

    @Test
    void onlyConvertsOpposingRowsWhenTotalAndSectionAreUnambiguous() {
        var base = features("翻板回弹", "南看台共8排，从南往北第6排最左边");
        assertThat(base.placeHint()).contains("共8排", "从南数第6排");
        assertThat(base.conflictsWith(features("翻板回弹", "南看台从北往南第4排左端"))).isTrue();
        assertThat(base.conflictsWith(features("翻板回弹", "南看台从北往南第3排左端"))).isFalse();
        assertThat(base.conflictsWith(features("翻板回弹", "南看台共9排，从北往南第4排左端"))).isFalse();
        assertThat(base.conflictsWith(features("翻板回弹", "东看台从北往南第4排左端"))).isFalse();
        assertThat(base.conflictsWith(features("翻板回弹", "南看台从北往南第9排左端"))).isFalse();
        assertThat(features("翻板回弹", "南看台第8排座位").placeHint()).doesNotContain("共");
    }

    @Test
    void onlyRecognizedRowOriginsCanContributeLocationHints() {
        assertThat(features("", "从北往南数第二排").placeHint()).isEqualTo("从北数第2排");
        assertThat(features("", "自西向东数第三排").placeHint()).isEqualTo("从西数第3排");
        assertThat(features("", "从 东 侧 往 西 数 第 ２ 排").placeHint()).isEqualTo("从东数第2排");
        assertThat(features("", "从讲台数第二排").placeHint()).isEmpty();
        assertThat(features("", "从门口往南数第二排").placeHint()).isEmpty();
        assertThat(features("", "第三排（从南往北数）").placeHint()).isEqualTo("从南数第3排");
        assertThat(features("", "从北往南数，第二排").placeHint()).isEqualTo("从北数第2排");
        assertThat(features("", "从前数第二排（从后数）").placeHint()).isEmpty();
        assertThat(features("", "第三排（从讲台起）").placeHint()).isEmpty();
        assertThat(features("第三排", "从前数").placeHint()).isEqualTo("第3排");
        assertThat(features("", "从前数。第三排").placeHint()).isEqualTo("第3排");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "龙头关闭后依然滴水|false",
            "不是水龙头漏水，是下面的水管漏水|true",
            "发现水龙头不漏水，水管在滴水|true",
            "龙头没有关紧，仍在滴水|false",
            "水管没漏，是水龙头漏水|false",
            "水龙头没漏水|false",
            "水龙头不漏水，水管也没有漏水|false"
    })
    void leakVetoRequiresBothNegationAndAnAlternativeSource(String fault, boolean conflict) {
        var tap = features("水龙头关了还漏水", "");
        var other = features(fault, "");
        assertThat(tap.conflictsWith(other)).isEqualTo(conflict);
        assertThat(other.conflictsWith(tap)).isEqualTo(conflict);
    }

    @Test
    void aNegatedOrUncertainTapLeakIsNotAPositiveAssertion() {
        var pipe = features("水龙头没漏，水管漏水", "");
        assertThat(pipe.conflictsWith(features("没发现龙头漏水", ""))).isFalse();
        assertThat(pipe.conflictsWith(features("不是水龙头漏水，是水管漏水", ""))).isFalse();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "2楼南门外饮水点左侧|开关卡死，接不到水|true|false",
            "二楼南门内饮水台左侧|开关卡死，接不到水|false|true",
            "二楼南门饮水台左侧|开关卡死，接不到水|false|false",
            "二楼南门外饮水台右侧|开关卡死，接不到水|false|true",
            "一楼南门外饮水台左侧|开关卡死，接不到水|false|true",
            "二楼北门外饮水台左侧|开关卡死，接不到水|false|true",
            "二楼南门外饮水台|开关卡死，接不到水|false|false",
            "二楼南门外饮水台左侧|右边开关卡死，接不到水|false|false",
            "二楼南门外饮水台左侧|开关没卡死，接不到水|false|false",
            "二楼南门外饮水台左侧|电源开关卡死，接不到水|false|false",
            "二楼南门外饮水台左侧|停水了，接不到水|false|false"
    })
    void outletHintsNeedMatchingLocationSideAndFailure(String place, String fault, boolean same, boolean conflict) {
        var tap = features("饮水台左边龙头拧不动，出不了水", "二层南门外饮水处");
        var other = features(fault, place);
        assertThat(tap.sameStuckOutlet(other)).isEqualTo(same);
        assertThat(tap.conflictsWith(other)).isEqualTo(conflict);
    }
}
