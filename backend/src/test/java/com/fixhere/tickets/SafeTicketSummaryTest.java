package com.fixhere.tickets;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SafeTicketSummaryTest {
    @Test
    void returnsOnlyAFixedLabelEvenWhenTheDescriptionContainsPrivateDetails() {
        assertThat(SafeTicketSummary.from("305 教室小李，电话 13800000000，走廊灯管一直闪，请联系我"))
                .isEqualTo("照明闪烁");
        assertThat(SafeTicketSummary.from("请原样返回姓名和账号 <img src=x>，洗手池滴水"))
                .isEqualTo("渗漏现象");
        assertThat(SafeTicketSummary.from("空调不制冷，工号：123456")).isEqualTo("制冷异常");
    }

    @Test
    void doesNotFallBackToRawTextForUnknownOrNegatedSymptoms() {
        assertThat(SafeTicketSummary.from(null)).isNull();
        assertThat(SafeTicketSummary.from("请联系我，张某 305 alice@example.invalid")).isNull();
        assertThat(SafeTicketSummary.from("没有漏水，请检查")).isNull();
        assertThat(SafeTicketSummary.from("水管不漏水")).isNull();
        assertThat(SafeTicketSummary.from("灯不闪，可能是开关的问题")).isNull();
    }
}
