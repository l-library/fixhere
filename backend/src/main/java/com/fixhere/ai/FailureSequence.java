package com.fixhere.ai;

import java.util.regex.Pattern;

/**
 * An observed change and its independent operating context. No equipment classes or scores.
 * This is unusable for matching until the caller also establishes physical identity.
 */
record FailureSequence(Change change, Phase phase, boolean afterRepair) {
    enum Change { INTERRUPTED, STATIONARY, LIGHT_CYCLE, POWER_CYCLE, MOTION_CYCLE }
    enum Phase { PERSISTS_OVERNIGHT, NEAR_END, RECURRING }

    private static final Pattern UNCLEAR = Pattern.compile(
            "没(?:有)?再|未再|没发生|不再|未见|未发现|没发现|没有发现|无异常|并非|不是|已恢复|恢复正常|正常了|"
            + "(?:没(?:有)?|未|并未)(?:出现|发生|发现)|(?:已经|一直|又能|现在|运行|使用)正常|没问题|无需维修|已解决|已处理|"
            + "怀疑|猜|可能|大概|好像|记不清|不确定|或者|隔壁|换到|旁边那|另一台|没有故障|[?？]|\\[已隐去]");
    private static final Pattern PAST = Pattern.compile("昨天|昨晚|昨早|前天|上周");
    private static final Pattern TODAY = Pattern.compile("今天|今早|今晨|今晚");
    private static final Pattern CONTINUES = Pattern.compile("仍|一直|还是|还[没不]|再[来插试次]|照样|依旧|一样");
    private static final Pattern NEAR_END = Pattern.compile(
            "(?:最后|剩下|还剩|剩余|快到结束).{0,4}(?:秒|分钟|阶段)|快结束|临近结束");
    private static final Pattern LIGHT_CYCLE = Pattern.compile("亮.{0,5}灭|灭.{0,5}亮");
    private static final Pattern POWER_CYCLE = Pattern.compile("有电.{0,5}没电|没电.{0,5}有电");
    private static final Pattern MOTION_CYCLE = Pattern.compile("一会儿转.{0,5}停|转转停停");
    private static final Pattern REPEATED = Pattern.compile("反复|时不时|总是|间歇|连[续着]|隔一会|一阵.{1,5}一阵");

    static FailureSequence extract(String description) {
        var repair = ObservationSummary.REPAIR.matcher(description);
        int end = 0;
        while (repair.find()) end = repair.end();
        String active = description.substring(end);
        if (end > 0) {
            // A repaired event is not current. Require an explicitly later observation.
            var later = TODAY.matcher(active);
            if (!PAST.matcher(description.substring(0, end)).find() || !later.find()) return null;
            active = active.substring(later.start());
        }
        if (UNCLEAR.matcher(active).find()) return null;
        String now = FaultEvidence.activeClauses(active);
        Change change = null;
        for (var item : Change.values()) {
            var pattern = switch (item) {
                case INTERRUPTED -> ObservationSummary.INTERRUPTED;
                case STATIONARY -> ObservationSummary.STATIONARY;
                case LIGHT_CYCLE -> LIGHT_CYCLE;
                case POWER_CYCLE -> POWER_CYCLE;
                case MOTION_CYCLE -> MOTION_CYCLE;
            };
            if (!pattern.matcher(now).find()) continue;
            if (change != null) return null;
            change = item;
        }
        if (change == null) return null;
        var past = PAST.matcher(now);
        if (past.find()) {
            if (TODAY.matcher(now).find(past.end()) && CONTINUES.matcher(now).find()) {
                return new FailureSequence(change, Phase.PERSISTS_OVERNIGHT, false);
            }
            return null;
        }
        if (TODAY.matcher(now).find() && NEAR_END.matcher(now).find()) {
            return new FailureSequence(change, Phase.NEAR_END, end > 0);
        }
        if (REPEATED.matcher(now).find()) return new FailureSequence(change, Phase.RECURRING, end > 0);
        return null;
    }

    boolean agrees(FailureSequence other) {
        return other != null && change == other.change && phase == other.phase
                && (phase == Phase.NEAR_END || !afterRepair && !other.afterRepair);
    }
}
