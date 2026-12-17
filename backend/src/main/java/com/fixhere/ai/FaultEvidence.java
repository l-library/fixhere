package com.fixhere.ai;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Fixed component/symptom pairs. Never retain the clauses that produced them. */
final class FaultEvidence {
    private static final Pattern SPACE = Pattern.compile("\\h+");
    private static final Pattern BREAK = Pattern.compile("[,，。！？!?；;\\r\\n]+|但是|不过|而是|但");
    private static final Pattern UNCERTAIN = Pattern.compile("可能|疑似|似乎|怀疑|不确定|好像|不清楚|是否|[?？]|没发现|未发现|没有发现");
    // A completed recovery ends the old event. Requests to repair and negations do not.
    static final String RECOVERY = "(?<![未没不能请等待])(?<!没有)(?:恢复正常|恢复了|修完后正常|"
            + "(?:问题|故障)已经?排除|(?:现在|目前|现已|已经?)正常了?)(?=$|[\\s，,。！!；;]|但|又|后来)";
    private static final Pattern RESOLVED = Pattern.compile(
            "(?:目前|现在|后来)?(?:问题|故障)?(?:(?:已经?|现已)(?:修好|修复|解决|处理完|恢复)|修好了|处理好了|解决了|开关正常了|"
            + RECOVERY + ")");
    // “停在原来的画面” describes a current failure. “原来有故障” describes an earlier one.
    private static final Pattern HISTORY = Pattern.compile("之前|曾经|(?<!在)原来|以前|上[次周月]|过去|修好后|修复后|又坏|再次");
    private static final String NOISE = "异响|噪[音声]|摩擦声|吱吱响|吱呀声|咔哒声";
    private static final String QUIET = "(?:没有|没|无|未|不再)(?:再|出现|明显的?)?(?:" + NOISE + ")";
    private static final Pattern NEGATED = Pattern.compile(
            "并非|不是|不再|排除|(?:没有|[没不无未])(?:再|在|曾|见|会|继续|(?:出现|发现|发生)过?)?"
            + "(?:任何|明显的?)?(?:漏水|滴水|渗水|水渍|水滴落|往下滴|闪|忽明忽暗|" + NOISE
            + "|响声|卡住|破损|松动|脱落|堵塞|断裂|歪|损坏|失灵|失效|回弹|(?:自己|自动)?弹回|往上翘)");
    private static final String DRY = "(?:口|出水口|按钮|按键|开关|龙头|键)?(?:按下|按了|时|完全|一直|也|仍然?){0,3}"
            + "(?:没有?水(?!渍)|不出水|接不到水|出不了水|无法出水|没反应)";
    private static final String FLOWING = "(?:口|出水口|按钮|按键|龙头)?(?:能接|能出|正常|有水)";
    private static final String SEAT_BOARD = "(?:[座坐]板|椅面|(?<!桌面)(?<!桌)翻板(?!桌))";
    // Tie the motion to the board itself, including “坐板压不住，一松手就往上翘”.
    private static final String REBOUND = SEAT_BOARD
            + "(?:放下去?|压下去?|按下去?|压不住|放不住|一?松手|松开|就|又|老是|总是|不停|一直|自己|自动|后|会|马上|立刻){0,6}"
            + "(?:\\n一?松手就?)?(?:回弹|弹回|往上翘)(?!(?:功能)?很?(?:正常|顺畅|没问题|失效|失灵|不了|不起来))";
    private static final String CHAIR = "(?:座椅|坐椅|排椅|椅子|座位)";
    private static final Pattern OTHER_CHAIR = Pattern.compile("(?:旁边的?|隔壁的?|另[一1]?[个张把]?的?)" + CHAIR);
    private static final String SCREW = "(?:螺丝|螺钉|螺栓)";
    private static final String UNDER_SEAT = "(?:下方|下面|底下|底部)的?";
    // A screw belongs to the seat support only when the base or floor fixing is explicit.
    private static final String BASE = "(?:底座|支架|底架|支脚|椅脚|椅腿)(?:的?(?:固定)?" + SCREW + ")?";
    private static final String FLOOR_FIXING = "(?:连接地面|与地面连接|固定在地面|地面固定|地脚)的?(?:固定)?" + SCREW;
    // A bare “支架” must start a clause, so “靠背有划痕，屏幕支架很稳” cannot veto a seat fault.
    private static final String SUPPORT = "(?:" + CHAIR + "的?|^|(?<=[,，。！？!?；;\\r\\n但]))"
            + "(?:(?:" + UNDER_SEAT + ")?(?:" + BASE + "|" + FLOOR_FIXING + ")"
            + "|" + UNDER_SEAT + "固定" + SCREW + ")";
    // Require a complete assertion. A prefix such as “没松” in “没松动吗” is insufficient.
    private static final String END_CLAUSE = "(?=$|[,，。！!；;\\r\\n]|但|不过|而是)";
    private static final String LAMP = "灯|照明";
    private static final String LAMP_PART = "(?:灯具?的?|^|(?<=[,，。！!；;\\r\\n但]))";
    private static final String COVER = "(?:灯罩|" + LAMP_PART + "(?:玻璃罩|透明罩))";
    private static final String INTACT = "(?:完好(?:无损)?|完整|(?:没有?|未|无)(?:破损|裂缝|裂纹|开裂))" + END_CLAUSE;
    private static final Pattern HOUSING_INTACT = Pattern.compile(LAMP_PART + "外壳" + INTACT);
    private static final Pattern UNCLEAR_LAMP = Pattern.compile(
            "(?:隔壁|旁边|相邻|另|不是|并非)的?[这那一1]?[盏个根]?(?:路灯|灯|照明)");

    private enum Symptom {
        SEAT_REBOUND("座板回弹", SEAT_BOARD, REBOUND,
                SEAT_BOARD + "(?:正常|完好|没问题|回弹(?:功能)?很?(?:正常|顺畅)|(?:没有?|不会?|无)(?:自己|自动)?(?:回弹|弹回))"),
        SEAT_SUPPORT("座椅支架松动", CHAIR + "|椅脚|椅腿|椅背|靠背",
                SUPPORT + "(?:有点|有些|明显|已经?|开始)?(?:松了|(?:松动|松脱|发松|不稳[固定]?|晃动|摇晃)了?)" + END_CLAUSE,
                "(?<!不是)(?<!并非)" + SUPPORT + "(?:很?(?:稳固|牢固|稳当|稳定)|很[稳牢]|(?:没有?|未|不)松动?)" + END_CLAUSE),
        BACKREST_SCRATCH("椅背划痕", "椅背|靠背",
                "(?:椅背|靠背)(?:表面|上面?)?(?:有(?:一[道条]|几道|多处|明显的?)?|被)?(?:划痕|刮痕|划伤|刮花)",
                "(?:椅背|靠背)(?:完好|没有划痕|没有刮痕)"),
        BACKREST("椅背破损", "椅背|靠背", "(?:椅背|靠背).{0,5}(?:裂开|开裂|破损|断裂|裂了)", "(?:椅背|靠背)(?:正常|完好)"),
        HOSE("软管渗漏", "软管", "软管.{0,10}(?:漏水|滴水|渗水|往下滴)", "软管.{0,4}(?:干的|没漏|不漏)"),
        WINDOW_TRACK("窗扇推拉困难", "窗|滑轨", "推不动|很难推动|推拉困难|推.{0,3}费劲|滑轨卡住|轨道变形", "推拉很?顺畅|推拉正常"),
        WINDOW_LOCK("窗锁故障", "窗", "(?:窗锁|搭扣).{0,5}(?:卡住|扣不上|扣不住|锁不上|松动)", "窗锁(?:可以扣上|能扣上|正常)"),
        CABINET_LOCK("柜门无法打开", "储物柜|柜门|柜子|更衣柜", "打不开|无法打开|钥匙[转拧]不动|锁芯卡住", "门(?:可以打开|能打开|打开正常)"),
        LABEL("标签脱落", "柜|标签", "标签.{0,3}(?:脱落|掉了)", "标签完好"),
        HEAT("吹风机不加热", "吹风机|干发器|电吹风", "不加热|没有热风|热风.{0,8}(?:失效|[凉冷]风|不热)|只吹[冷凉]风", "热风(?:功能)?正常|加热正常"),
        AIRFLOW("吹风机无风", "吹风机|干发器|电吹风", "没有风|不出风|没风|风扇不转", "风量很大|(?<!没)有风|风扇在转"),
        COLD("冷水口不出水", "饮水[机台处点]", "冷水" + DRY, "冷水" + FLOWING),
        HOT("热水口不出水", "饮水[机台处点]", "热水" + DRY, "热水" + FLOWING),
        DOOR_NOISE("门开合异响", "玻璃门|开门|关门|门铰链|闭门器", NOISE, QUIET),
        CLOSER("门无法关闭", "玻璃门|关门|闭门器", "闭门器.{0,4}(?:损坏|失灵)|无法关闭|关不上|不会自己合上", "门能关上|关门正常"),
        AIM("灯架方向偏移", "灯|聚光点|光斑", "(?:灯架|固定架).{0,5}(?:歪|转了方向|偏)|(?:聚光点|光斑)偏", "灯架正常|方向正常"),
        MOUNT("灯架松动", "灯", "灯架(?:松了|松动)", "灯架正常|灯架牢固"),
        LAMP_COVER("灯罩破损", LAMP, COVER + "(?:的?(?:边沿|边缘|表面))?(?:已经?|有)?"
                + "(?:(?:破损|破裂|碎裂|开裂|裂开|脱落|裂纹|裂缝)了?|裂了一条缝|[破碎掉裂]了|[掉缺碎]了?一[角块])" + END_CLAUSE,
                "(?<!不是)(?<!并非)" + COVER + INTACT),
        LAMP_STUCK_ON("照明无法关闭", LAMP,
                "(?:(?:灯光?|照明)也?|(?:亮着|常亮|一直亮)\\n?)(?:关不掉|关不了|无法关闭|熄不灭)" + END_CLAUSE,
                "(?:灯光?|照明)(?:能|可以)正常关闭" + END_CLAUSE),
        FLICKER("照明闪烁", "灯|照明", "闪烁|忽明忽暗|一直闪|总在闪|总是闪|一闪一闪", "(?:没|没有|未|不)(?:在|再)?闪"),
        AC_NOISE("空调异响", "空调", NOISE, QUIET),
        COOLING("空调制冷异常", "空调", "不制冷|无法制冷|制冷失效|制冷不行|一点也不凉", "制冷正常"),
        CEILING("顶部渗水", "天花板|屋顶|房顶", "水渍|水滴落|渗水|漏水|滴水|往下滴|湿了一片", "没有水渍|不漏水");

        final String label;
        final Pattern fixture;
        final Pattern failed;
        final Pattern working;

        Symptom(String label, String fixture, String failed, String working) {
            this.label = label;
            this.fixture = Pattern.compile(fixture);
            this.failed = Pattern.compile(failed);
            this.working = Pattern.compile(working);
        }
    }

    private final Set<Symptom> active = EnumSet.noneOf(Symptom.class);
    private final Set<Symptom> normal = EnumSet.noneOf(Symptom.class);
    private final boolean intactHousing;
    private final boolean uncertain;

    FaultEvidence(String description, String location, String current, boolean ambiguousPole) {
        String compact = SPACE.matcher(description).replaceAll("");
        String context = location + "\n" + compact;
        String currentContext = location + "\n" + current;
        boolean unclear = UNCERTAIN.matcher(context).find() || HISTORY.matcher(compact).find();
        boolean unclearLamp = ambiguousPole || unclear || UNCLEAR_LAMP.matcher(context).find();
        for (var symptom : Symptom.values()) {
            // A question or a statement about the next chair is not evidence about this support.
            if (symptom == Symptom.SEAT_SUPPORT && (unclear || OTHER_CHAIR.matcher(context).find())) continue;
            if (unclearLamp && (symptom == Symptom.LAMP_COVER || symptom == Symptom.LAMP_STUCK_ON)) continue;
            // A fixture mentioned only in a denied clause cannot explain a different active symptom.
            if (symptom.working.matcher(compact).find() && symptom.fixture.matcher(context).find()) normal.add(symptom);
            if (symptom.failed.matcher(current).find() && symptom.fixture.matcher(currentContext).find()) active.add(symptom);
        }
        // “外壳完好” alone cannot establish the state of the shade. Require a distinct control fault.
        intactHousing = active.size() == 1 && active.contains(Symptom.LAMP_STUCK_ON)
                && HOUSING_INTACT.matcher(compact).find();
        uncertain = unclear || !Collections.disjoint(active, normal);
    }

    // Only an intermediate input for the keyword allowlist, never a model payload.
    static String activeClauses(String description) {
        var parts = BREAK.split(SPACE.matcher(description).replaceAll(""));
        var text = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (NEGATED.matcher(part).find() || RESOLVED.matcher(part).find()
                    || UNCERTAIN.matcher(part).find() || HISTORY.matcher(part).find()) continue;
            if (i + 1 < parts.length && RESOLVED.matcher(parts[i + 1]).lookingAt()) continue;
            text.append(part).append('\n');
        }
        return text.toString();
    }

    String hint() {
        String faults = active.stream().filter(s -> !normal.contains(s)).map(s -> s.label).collect(Collectors.joining(" "));
        if (uncertain) return faults;
        if (normal.contains(Symptom.SEAT_SUPPORT)) faults += " 座椅支架稳固";
        if (normal.contains(Symptom.LAMP_COVER)) faults += " 灯罩完好";
        if (intactHousing) faults += " 灯具外壳完好";
        return faults.strip();
    }

    boolean conflictsWith(FaultEvidence other) {
        if (uncertain || other.uncertain || !Collections.disjoint(active, other.active)) return false;
        return !Collections.disjoint(active, other.normal) || !Collections.disjoint(normal, other.active)
                || intactHousing && other.active.contains(Symptom.LAMP_COVER)
                || other.intactHousing && active.contains(Symptom.LAMP_COVER)
                || active.contains(Symptom.COLD) && other.active.contains(Symptom.HOT)
                || active.contains(Symptom.HOT) && other.active.contains(Symptom.COLD);
    }

    boolean sameSpecificFault(FaultEvidence other) {
        if (uncertain || other.uncertain || active.size() != 1 || !active.equals(other.active)) return false;
        // A broad symptom such as a flashing light alone cannot identify a particular fixture.
        return switch (active.iterator().next()) {
            case SEAT_REBOUND, SEAT_SUPPORT, HOSE, CABINET_LOCK, HEAT, COLD, HOT, DOOR_NOISE, AIM, CEILING -> true;
            default -> false;
        };
    }

    boolean needsSeatPosition() {
        return active.contains(Symptom.SEAT_REBOUND) || active.contains(Symptom.SEAT_SUPPORT);
    }

    boolean needsOrdinal() {
        return active.contains(Symptom.CABINET_LOCK);
    }
}
