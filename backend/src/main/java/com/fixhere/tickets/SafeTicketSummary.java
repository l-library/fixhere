package com.fixhere.tickets;

import java.util.List;
import java.util.regex.Pattern;

/** Public summaries may contain only these fixed labels. Never excerpt or interpolate user text. */
final class SafeTicketSummary {
    private SafeTicketSummary() {}

    private record Rule(String label, Pattern pattern) {
        Rule(String label, String expression) {
            this(label, Pattern.compile(expression));
        }
    }

    private static final Pattern NEGATED = Pattern.compile(
            "没有|不是|并非|不再|(?:不|无|未|不会|并未)(?:漏水|滴水|渗水|闪|堵塞|松动|破损|异响|噪音)");

    private static final List<Rule> RULES = List.of(
            new Rule("照明闪烁", "(?:灯|照明).{0,12}(?:闪|忽明忽暗)"),
            new Rule("照明失效", "(?:灯|照明).{0,12}(?:不亮|无法点亮|亮不起来)"),
            new Rule("制冷异常", "(?:不制冷|无法制冷|制冷失效)"),
            new Rule("渗漏现象", "漏水|滴水|渗水"),
            new Rule("排水不畅", "堵塞|排不出去|下水慢"),
            new Rule("开合异常", "关不上|打不开|锁不上|卡住|扣不住"),
            new Rule("部件松脱", "松动|脱落|松脱"),
            new Rule("部件损坏", "裂缝|断裂|破损|开裂|碎裂"),
            new Rule("异常声响", "异响|噪音"));

    static String from(String description) {
        if (description == null || NEGATED.matcher(description).find()) return null;
        return RULES.stream().filter(rule -> rule.pattern().matcher(description).find())
                .map(Rule::label).findFirst().orElse(null);
    }
}
