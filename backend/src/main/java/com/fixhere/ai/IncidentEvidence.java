package com.fixhere.ai;

import java.util.EnumSet;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Keep the object, symptom and time course separate. Only fixed labels leave this class. */
final class IncidentEvidence {
    enum Signal {
        POWER_LOSS("供电中断", "断电|停电|断了电|没电|突然掉电|供电不稳|供电中断|接触不良|有电.{0,5}断了|供电不太稳"),
        TRIP("跳闸", "跳闸|跳电"),
        START("无法启动", "无法启动|开不了机|不能开机|开机没反应|启动不了|按开始没反应"),
        NO_RESPONSE("操作无响应", "没反应|没有反应|无响应|不起作用"),
        SENSOR("感应失效", "感应.{0,6}(?:不灵|失效|没反应)|不自动冲水|手动.{0,6}才出水|得按.{0,4}才能冲"),
        CONTINUOUS("持续出水", "一直冲|停不下水|不停冲水|一直流水"),
        LEAK("渗漏", "漏水|滴水|渗水|水从.{0,8}(?:缝|接口).{0,6}(?:浇|流|滴)|漏得厉害"),
        BLOCKED("排水不畅", "堵塞|堵住|堵了|积水|下水慢|漫出来"),
        JAM("卡滞", "卡住|卡死|卡在|收不到位|拉不到|升不回去|转不动"),
        LOCK("无法解锁", "不解锁|无法解锁|门.{0,6}打不开|拉不开门"),
        SLIP("传动空转", "空转|转.{0,5}(?:圈|下).{0,4}(?:没动|不动)"),
        TILT("倾斜", "歪[了着斜]|往.{0,4}歪|斜[了下]|一边高一边低|一头高一头低|一端下沉|高低不平"),
        LOOSE("连接松动", "松动|松脱|晃得|站不稳|摇晃|一起晃|跟着晃"),
        SPLIT("接缝开裂", "裂开|脱开|开裂|裂缝"),
        LINE("输出条纹", "黑线|黑道|竖杠|条纹|横纹|竖纹|黑条|竖线"),
        TINT("显示偏色", "偏色|色偏|颜色.{0,5}(?:来回跳|失真|不正常)|发[紫绿红蓝黄]|一片[紫绿红蓝黄]|粉紫色"),
        FROZEN("显示停滞", "(?:屏|画面|显示|号码|数字).{0,10}(?:停在|不动|卡住|冻结|没往下走|不更新|不刷新)"),
        PAPER("出纸异常", "不出纸|没出纸|卡纸|拿不到小票|不吐纸|小票.{0,10}卡住"),
        READ("识别失败", "读不到|识别不[了出]|读不出|无法识别|感应不到"),
        SOUND("无声音", "没声音|没有声音|没声了|声音都没有|不出声");

        final String label;
        final Pattern words;

        Signal(String label, String expression) {
            this.label = label;
            words = Pattern.compile(expression);
        }
    }

    // Distinctive component words may occur in the place, even if the reported fault is colloquial.
    private static final Pattern COMPONENT = Pattern.compile(
            "打印机|打印角|复印机|投影仪?|幕布|屏幕|显示屏|展示屏|取餐屏|叫号|闸机|终端|借还机|借还书机|"
            + "地插|插座|插孔|电源|充电桩|感应器|冲水|水阀|水泵|排水槽|雨水槽|檐沟|落水管|接头|接口|"
            + "立柱|扶手|网柱|底座|摇把|手柄|滑轮|绳子|晾衣架|晒衣杆|洗衣机|烘干机|滚筒|"
            + "风机|升降机|电梯|电机|风扇|门禁|读卡器|按钮|传感器|摄像头|扬声器|音箱");
    private static final Pattern REPAIRED = Pattern.compile(
            "(?<!未)(?<!没)(?<!没有)(?<!等)(?<!待)(?<!请)(?<!能)"
            + "(?:修好了|修好后|修复了|修复后|修过了|已经?(?:修好|修复|处理完|解决|恢复正常)|固定好了)|"
            + FaultEvidence.RECOVERY);
    private static final Pattern AGAIN = Pattern.compile(
            "复发|又坏|再发|(?:又|再次|重新|仍然|还是).{0,5}(?:失效|没电|不行|出问题|断|漏|卡|晃|停|松|歪|坏)");
    private static final Pattern VARIABLE = Pattern.compile(
            "间歇|时[好有]时[坏无]|时不时|偶尔|有时|有时候|隔一会|一会儿又|反复|自己又?好|又恢复|又能用|又亮了|又变正常|这回.{0,4}好的");
    private static final Pattern DOUBT = Pattern.compile(
            "疑似|可能|好像|不确定|没记|记不清|不是|不再|并非|曾经|以前|之前|上周|上次|隔壁|旁边那|另(?:一(?!头|端)|[个台])|[?？]");
    private static final Pattern DENIED = Pattern.compile(
            "未出现|没有出现|未发现|没有发现|没有再|不曾|并无|(?:没有?|不|未|无|看不到)(?:再|发生|出现|出过)?(?:任何|明显的?)?"
            + "(?:断电|停电|卡住|条纹|黑线|黑道|竖杠|色偏|偏色|倾斜|松动|跳闸|裂开|漏水|卡纸|失效|空转|堵塞|晃|复发)");
    private static final Pattern DISPLAY = Pattern.compile("画面|屏|投影|幕布|显示|课件");
    private static final Pattern PRINT = Pattern.compile("打印|复印|纸|印出|印讲义|打资料");
    private static final Pattern FIXTURE = Pattern.compile("投影仪?|幕布|显示屏|展示屏|终端|打印机|复印机|刷卡机|读卡器|显示器|电视");
    private static final Pattern AMBIGUOUS_SITE = Pattern.compile(
            "号|编号|[0-9一二两三四五六七八九十][台座列]|[栋幢]|[^0-9一二三四五六七八九十]楼|或|附近|另一|多个|\\[已隐去]");

    private final Set<Signal> active = EnumSet.noneOf(Signal.class);
    private final CandidateSemantics semantics;
    private final String parts;
    private final String timing;
    private final String fixture;
    private final boolean cautious;
    private final boolean restored;
    private final boolean manualBraking;

    IncidentEvidence(String description, String location, String current) {
        var repair = REPAIRED.matcher(description);
        int end = 0;
        while (repair.find()) end = repair.end();
        boolean repaired = end > 0;
        boolean variable = VARIABLE.matcher(description).find();
        cautious = repaired || DOUBT.matcher(description + "\n" + location).find() || DENIED.matcher(description).find();

        // A negative follow-up such as “复查也没晃” is not a recurrence.
        String after = description.substring(end);
        String now = repaired ? FaultEvidence.activeClauses(after.replace("再次", "又")) : current;
        StringBuilder clauses = new StringBuilder();
        for (String clause : now.split("\n")) {
            if (!DENIED.matcher(clause).find()) clauses.append(clause).append('\n');
        }
        String context = location + "\n" + clauses;
        semantics = CandidateSemantics.extract(location, clauses.toString());
        fixture = AMBIGUOUS_SITE.matcher(location).find() ? null : DuplicateFeatures.unique(FIXTURE, location, m ->
                m.group().equals("幕布") && description.contains("投") ? "投影" : canonical(m.group()));
        parts = COMPONENT.matcher(CandidateSemantics.withoutLandmarks(location) + "\n" + clauses)
                .results().map(m -> canonical(m.group())).distinct().limit(4)
                .collect(Collectors.joining(" "));
        for (Signal signal : Signal.values()) {
            if (signal == Signal.TINT && !DISPLAY.matcher(context).find()) continue;
            if (signal == Signal.LINE && !PRINT.matcher(context).find()) continue;
            if (signal.words.matcher(clauses).find()) active.add(signal);
        }
        boolean recurrence = repaired && (!active.isEmpty() || AGAIN.matcher(clauses).find()
                || ObservationSummary.STATIONARY.matcher(clauses).find()
                || after.contains("又坏") && !DENIED.matcher(after).find()
                || !new FaultEvidence(after, location, clauses.toString(), false).hint().isEmpty());
        restored = repaired && !recurrence;
        manualBraking = !repaired && !cautious && ObservationSummary.MANUAL_BRAKING.matcher(clauses).find();
        // New descriptive cues can describe a later symptom, but cannot re-enable local matches.
        boolean laterSymptom = restored && !semantics.symptoms().isEmpty();
        timing = recurrence || laterSymptom ? "维修后再发" : restored ? "曾维修恢复" : variable ? "间歇出现" : "";
    }

    private static String canonical(String component) {
        return switch (component) {
            case "投影仪" -> "投影";
            case "展示屏" -> "显示屏";
            case "借还书机" -> "借还机";
            case "晒衣杆" -> "晾衣杆";
            default -> component;
        };
    }

    static String canonicalNoun(String noun) {
        return COMPONENT.matcher(noun).replaceAll(m -> canonical(m.group()));
    }

    String hint(String componentHint) {
        String primary = componentHint.isEmpty() ? active.stream().map(s -> s.label).collect(Collectors.joining(" "))
                : componentHint;
        return (primary + " " + semantics.symptoms()).strip();
    }

    String contextHint(boolean includeParts) {
        if (!includeParts && semantics.symptoms().isEmpty()) return timing;
        return (parts + " " + timing + " " + semantics.context()).strip();
    }

    String positionHint() {
        return semantics.position();
    }

    boolean hasSignal() {
        return !active.isEmpty() || !semantics.symptoms().isEmpty();
    }

    boolean reliable() {
        return !cautious && !restored;
    }

    boolean has(Signal signal) {
        return active.contains(signal);
    }

    boolean describes(String label) {
        return semantics.symptoms().contains(label);
    }

    boolean sameDistinctiveFailure(IncidentEvidence other) {
        if (cautious || other.cautious || active.size() != 1 || !active.equals(other.active)) return false;
        return switch (active.iterator().next()) {
            case LINE, TINT, FROZEN, PAPER, TRIP, SLIP, LOCK, READ -> true;
            default -> false;
        };
    }

    boolean sameFixture(IncidentEvidence other) {
        return fixture != null && fixture.equals(other.fixture);
    }

    boolean complementaryMotion(IncidentEvidence other) {
        return manualBraking && other.reliable() && other.describes("闭合冲击")
                || other.manualBraking && reliable() && describes("闭合冲击");
    }

    boolean corroboratesImpact(IncidentEvidence other) {
        return manualBraking && describes("部件垂落") && semantics.context().contains("连接杆")
                && other.reliable() && other.describes("闭合冲击") && other.semantics.context().contains("松手后");
    }

    boolean repaired() {
        return restored;
    }

    boolean conflictsWith(IncidentEvidence other) {
        if (cautious || other.cautious || active.size() != 1 || other.active.size() != 1) return false;
        return active.contains(Signal.SENSOR) && other.active.contains(Signal.CONTINUOUS)
                || other.active.contains(Signal.SENSOR) && active.contains(Signal.CONTINUOUS);
    }
}
