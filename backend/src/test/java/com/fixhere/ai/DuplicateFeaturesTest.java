package com.fixhere.ai;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.assertj.core.api.Assertions.assertThat;

class DuplicateFeaturesTest {
    private static DuplicateFeatures features(String description, String location) {
        return new DuplicateFeatures(ReportAssistant.redact(description), ReportAssistant.redact(location));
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
            "从左数第二张桌子|从左数第三盏灯|false",
            "从左数第二个|洗手间|false"
    })
    void rejectsOnlyComparableUnambiguousPositions(String place, String otherPlace, boolean conflict) {
        var left = features("", place);
        var right = features("", otherPlace);
        assertThat(left.conflictsWith(right)).isEqualTo(conflict);
        assertThat(right.conflictsWith(left)).isEqualTo(conflict);
    }

    @Test
    void onlyRecognizedRowOriginsCanContributeLocationHints() {
        assertThat(features("", "从北往南数第二排").placeHint()).isEqualTo("从北数第2排");
        assertThat(features("", "自西向东数第三排").placeHint()).isEqualTo("从西数第3排");
        assertThat(features("", "从 东 侧 往 西 数 第 ２ 排").placeHint()).isEqualTo("从东数第2排");
        assertThat(features("", "从讲台数第二排").placeHint()).isEmpty();
        assertThat(features("", "从门口往南数第二排").placeHint()).isEmpty();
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
