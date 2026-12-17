package com.fixhere.ai;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Extra observations for the model only. Neither the extraction nor the labels depend on
 * category names. Accept a finite output vocabulary, never copy free text from another user.
 */
public record ObservationSummary(String effects, String position, boolean tentative) {
    private record Cue(String label, Pattern pattern) {
        Cue(String label, String expression) { this(label, Pattern.compile(expression)); }
    }

    private static final Pattern EXCLUDE = Pattern.compile(
            "并无|未发现|没有发现|没发现|不存在|不再|并非|不是|恢复正常|已恢复|没再|未再|没有再|"
            + "没(?:有)?(?:出现|发生|发现)|从未|无需|正常运行|未见|没有异常|没问题|正常的|上回|以往");
    static final Pattern REPAIR = Pattern.compile(
            FaultEvidence.RECOVERY + "|(?<![未没不能请等待])(?<!没有)(?:修好|修完|修复了|修复后|已修复|已经处理|已处理完|调整好|调好|固定好了)");
    private static final Pattern RECURRENCE = Pattern.compile("又|再次|重新|仍然|还是|复发");
    private static final Pattern DURATION = Pattern.compile("一直|仍然|还在|不停|持续|每次|总是");
    private static final Pattern REPEATED = Pattern.compile("反复|间歇|时不时|偶尔|有时|一阵.{1,4}一阵");
    private static final Pattern RAIN = Pattern.compile(
            "(?<![没未不无])(?<!没有)(?:降|下过?|落|大|这场|淋|渗|滴)雨|雨[天后]");
    private static final Pattern PERIOD = Pattern.compile("今天早上|今早|今晨|今天上午|今上午|今天下午|昨晚|昨天晚上|昨天早上|昨早|昨天|前天");
    private static final Pattern CHANGE = Pattern.compile(
            "(?:偶尔|间歇|有时|时好时坏).{0,30}(?:现在|后来|开始|已经).{0,8}(?:一直|彻底|完全|都不)"
            + "|(?:彻底|完全|一直).{0,20}(?:原先|前几天|先前).{0,8}(?:偶尔|有时|间歇)");
    private static final Pattern WET = Pattern.compile("漏|滴|湿|渗|水[流沿顺]|积水");
    static final Pattern MANUAL_BRAKING = Pattern.compile(
            "(?<!不)(?<!无)(?<!没)(?:只能|必须|需要|得).{0,5}(?:用手|手动|扶着|托着|拽住|拉住|按住)"
            + ".{0,6}(?:慢慢|缓慢|轻轻|减速).{0,2}(?:关|合上|闭合)");
    private static final String UNABLE = "(?:不能|无法|没能|没有?|不再能|不肯|完全不|根本不|不)";
    private static final String BRIEF = "(?:几|数|[一二两三四五六七八九十0-9]{1,3})(?:秒钟?|分钟?)";
    static final Pattern STATIONARY = Pattern.compile(UNABLE + "转(?:动|起来)?(?!向|弯|发|交|接)|转不起来");
    static final Pattern INTERRUPTED = Pattern.compile("(?:" + BRIEF + "(?:钟|后)?[\\p{IsHan}]{0,2}|刚.{0,6})"
            + "(?:(?:就|便|马上|立刻|自动|自己){1,3}|(?=断掉|停了|熄灭))(?:停|断|灭|熄|关|退出)");
    private static final Cue[] EFFECTS = {
            new Cue("无法转动", STATIONARY),
            new Cue("运动停止", "卡着不[动走]|不往.{0,3}走|突然停住|停在半路|运转中断"),
            new Cue("无法移动", "拉不动|推不动|移不动|拖不动|无法移动|滑不动"),
            new Cue("无法固定", "(?:夹|挂|扣|插|固定|卡|撑|锁|停|咬)不住|没(?:有)?固定住|固定不了"),
            new Cue("受力晃动", "(?:一[按推碰拉抓踩扶压握拽]|受力|用力|跟着|一块|一起).{0,5}(?<![没不未])晃"),
            new Cue("短时运行后中断", INTERRUPTED),
            new Cue("调节无效", "(?:调节|调高|调低|调到|调了|调过).{0,12}(?:没用|没反应|没有变化|不变|无效|没变|没效果)"),
            new Cue("液体滴落", "(?:往下|向下|一直|不停|还在|不断|仍在|始终|一滴一滴)(?:地)?滴(?!答|声)|(?<![不未没])滴(?:雨水|[着下出].{0,2}[水油液])"),
            new Cue("液体渗入", "(?<![未不没])渗(?:水|雨|液|油|进|入)|(?:雨|水|液|油).{0,6}(?:渗进|往里渗)"),
            new Cue("液体沿表面流动", "(?:有水|液体|雨水|油|水流).{0,4}(?:沿|顺着).{0,7}(?:流|往下|往里)"),
            new Cue("受力后松脱", "(?:一拉|一碰|一推|插进|一放手|一松手).{0,8}(?:掉下来|脱开|滑出来|掉下|往下掉)"),
            new Cue("闭合冲击", "(?:松手|放手|撒手|关上).{0,8}(?:砰|猛地|重重).{0,5}(?:甩|砸|撞|弹)"),
            new Cue("需手动减缓闭合", MANUAL_BRAKING),
            new Cue("温度偏高", "(?:很|太|特别|异常|越来越|明显)(?:热|烫)|降不下来"),
            new Cue("未降温", "(?:完全|一点|始终|根本|怎么).{0,3}不(?:凉|冷)|温度不降"),
            new Cue("异常熄灭", "(?:突然|自行|自己|时不时|间歇)(?:地)?(?:熄|灭)|灭.{0,4}再亮"),
            new Cue("异常松脱", "(?:底|脚|接头|根部|接口|扣|固定处|边缘).{0,3}(?<![没不未])松了")
    };
    // Only assign a functional role when it occurs in the same active clause as an effect.
    private static final Cue[] ROLES = {
            new Cue("传动部位", "传动|转轴|轴承|滚轮|齿轮|皮带|轮盘"),
            new Cue("连接部位", "接缝|焊缝|连接处|紧固|连接件|接头|接口"),
            new Cue("固定部位", "卡扣|底座|支架|支脚|夹具|基座|固定件"),
            new Cue("控制部位", "控制面板|控制器|按键|按钮|开关|调节器"),
            new Cue("接电部位", "通电|供电|充电|电源|插头|插座|电池"),
            new Cue("流体通路", "出水|进水|水路|管路|导管|阀门|排液|液压")
    };
    private static final Cue[] POSITION = {
            new Cue("半层", "半层|[楼层]和.{1,4}[楼层](?:中间|之间)"),
            new Cue("下端", "下端|底端|最下面|底部|最底下"),
            new Cue("上端", "上端|顶端|最上面|顶部|最顶上"),
            new Cue("转弯处", "转弯|拐弯|拐角|弯道"),
            new Cue("靠近入口", "刚进门|靠门|门边|进门处"),
            new Cue("正门", "正门|主入口|大门正面"),
            new Cue("靠墙", "靠.{0,1}墙|沿墙|墙根"),
            new Cue("连廊", "连廊|连接走廊"),
            new Cue("楼梯", "[东西南北]梯|楼梯"),
            new Cue("坡道", "坡道|斜坡"),
            new Cue("进入前", "(?:刚要|正要|准备)(?:进入|上|进)|进入前|上桥前"),
            new Cue("离开后", "刚出|穿过|过了.{0,4}(?:桥|门|口)|走出")
    };
    private static final Cue[] LOCAL = {
            new Cue("上缘", "上沿|顶边|上缘|上边缘|上端接缝"),
            new Cue("下缘", "下沿|底边|下缘|下边缘|下端接缝"),
            new Cue("下端", "(?:坡道|台阶|楼梯|坡|斜道)(?:的)?(?:底下|最下面|下端|底端)"),
            new Cue("上端", "(?:坡道|台阶|楼梯|坡|斜道)(?:的)?(?:顶上|最上面|上端|顶端)"),
            new Cue("转弯处", "转弯|拐弯|拐角|弯道"),
            new Cue("外侧", "外圈|外边的|外侧"),
            new Cue("内侧", "内圈|内边的|内侧"),
            new Cue("首个", "(?:第一|头一)(?:扇|个|台|块|根|盏|段|张|节)"),
            new Cue("尽头", "靠里头|最里面|最里头|最末端"),
            new Cue("靠近终点", "离终点.{0,8}不远|终点(?:线)?旁"),
            new Cue("靠近起点", "离起点.{0,8}不远|起点(?:线)?旁")
    };
    private static final Pattern UNCERTAIN = Pattern.compile("可能|好像|大概|不确定|记不清|忘了|不记得|不清楚|[?？]");
    private static final Pattern PORT = Pattern.compile(
            "(?<![a-zA-Z0-9零〇一二三四五六七八九十])" + DuplicateFeatures.NUMBER
            + "(?:号(?:插)?口|号端口|口)(?=$|[,。\\s])");

    public static ObservationSummary from(String description, String location) {
        var effects = new LinkedHashSet<String>();
        var position = new LinkedHashSet<String>();
        boolean tentative = UNCERTAIN.matcher(location).find();
        if (!tentative) {
            collect(POSITION, location, position);
            String source = UNCERTAIN.matcher(description).find() || EXCLUDE.matcher(description).find()
                    ? location : location + "\n" + description;
            String orientation = DuplicateFeatures.unique(ReferenceEvidence.FRAME, source, m ->
                    (m.group(1).startsWith("背") ? "背向" : "面向") + "参照物" + m.group(3) + "侧");
            if (orientation != null) position.add(orientation);
            Integer port = DuplicateFeatures.unique(PORT, location, m -> DuplicateFeatures.number(m.group(1)));
            if (port != null && port > 0 && !location.matches(".*(?:或|[、/]|隔壁|旁边).*")) {
                position.add("端口" + port + "号");
            }
        }

        // Avoid joining a movement, negation or repair in one clause to an unrelated subject.
        var repair = REPAIR.matcher(description);
        int start = 0;
        while (repair.find()) start = repair.end();
        String after = description.substring(start);
        if (start == 0 || RECURRENCE.matcher(after).find()) {
            boolean rain = false, wet = false;
            var sequence = new StringBuilder();
            for (String clause : FaultEvidence.activeClauses(after).split("\\n")) {
                if (clause.isBlank() || EXCLUDE.matcher(clause).find() || UNCERTAIN.matcher(clause).find()) continue;
                sequence.append(clause).append(' ');
                rain |= RAIN.matcher(clause).find();
                wet |= WET.matcher(clause).find();
                if (!tentative) collect(LOCAL, clause, position);
                var observed = new LinkedHashSet<String>();
                collect(EFFECTS, clause, observed);
                if (observed.isEmpty()) continue;
                effects.addAll(observed);
                collect(ROLES, clause, effects);
                if (REPEATED.matcher(clause).find()) effects.add("间歇出现");
                else if (DURATION.matcher(clause).find()) effects.add("持续发生");
            }
            // Context (for example a retest date) cannot by itself establish a new failure.
            if (start > 0 && !effects.isEmpty()) effects.add("维修后再发");
            if (rain && wet) effects.add("降雨时段");
            // A relative time is not a timestamp. Do not join distinct days into a single claim.
            String period = DuplicateFeatures.unique(PERIOD, sequence.toString(), m -> switch (m.group()) {
                case "今天早上", "今晨", "今天上午", "今上午" -> "今早";
                case "昨天晚上" -> "昨晚";
                case "昨天早上" -> "昨早";
                default -> m.group();
            });
            if (period != null) effects.add(period);
            if (CHANGE.matcher(sequence).find()) effects.add("间歇转持续");
        }
        return new ObservationSummary(String.join(" ", effects), String.join(" ", position), tentative);
    }

    private static void collect(Cue[] cues, String source, Set<String> out) {
        for (var cue : cues) if (cue.pattern.matcher(source).find()) out.add(cue.label);
    }
}
