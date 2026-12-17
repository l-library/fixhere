package com.fixhere.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class AssetPositionConflictTest {
    private static DuplicateFeatures location(String text) {
        return new DuplicateFeatures("持续异响", ReportAssistant.redact(text));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "南区检修梯，右侧底端|南区检修梯，右侧顶端平台",
            "实验楼传送带，往上走左手边最下端|实验楼传送带，左侧上端转弯平台",
            "展厅导轨，顶端|展厅导轨，下端"
    })
    void rejectsOppositeEndsOfOneNamedStructure(String first, String second) {
        var a = location(first);
        var b = location(second);
        assertThat(a.conflictsWith(b)).isTrue();
        assertThat(b.conflictsWith(a)).isTrue();
        assertThat(a.sameSpecificFaultAtSite(b)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "实验楼传送带，下端", "实验楼传送带，往上走左手边最底端",
            "实验楼传送带，往上走", "实验楼传送带，起步处", "实验楼传送带",
            "实验楼传送带，从上端往下端", "实验楼传送带，上端或底端", "实验楼传送带，上端旁边的设备",
            "实验楼传送带，底端旁设备的上端", "实验楼传送带，可能是上端", "实验楼传送带，上端附近",
            "实验楼传送带，上端，位置不确定", "实验楼扶梯，上端", "上端"
    })
    void avoidsInferringEndFromMotionOrAnUnrelatedObject(String place) {
        var a = location("实验楼传送带，左侧最下端");
        var b = location(place);
        assertThat(a.conflictsWith(b) || b.conflictsWith(a)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"入口", "一楼大厅", "上端机房", "可能是展厅导轨", "展厅导轨或吊架",
            "站台旁", "展柜对面", "导轨和吊架"})
    void requiresASpecificUnambiguousStructure(String name) {
        var a = new AssetPosition(name + ",上端");
        var b = new AssetPosition(name + ",下端");
        assertThat(a.conflictsWith(b) || b.conflictsWith(a)).isFalse();
        assertThat(a.hint()).doesNotContain(name);
        assertThat(b.hint()).doesNotContain(name);
    }
}
