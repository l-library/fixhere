package com.fixhere.ai;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Descriptive cues for a redacted candidate. Never used as proof of identity or conflict. */
record CandidateSemantics(String symptoms, String context, String position) {
    private record Cue(String label, Pattern pattern) {
        Cue(String label, String expression) {
            this(label, Pattern.compile(expression));
        }
    }

    // Match observable changes independently of the fixture. In particular, distinguish a
    // moving support from a jammed control and poor drainage from an excessive temperature.
    private static final Cue[] EFFECTS = {
            new Cue("受力转动", "(?:踩|踏|握|按|碰|扶).{0,8}(?:会转|跟着转|就转|打转)|(?:防滑|套筒|横杆|踏板|把手|踏棍).{0,6}(?:会转|能滚动|打转|转圈)"),
            new Cue("受力翘动", "跷跷板|(?:踩|压|按|碰|一头|一端|另.{0,2}头|这头|那头).{0,10}(?:翘起|抬起|抬高|下陷|往下沉)"),
            new Cue("自行下滑", "(?:自己|自行|松手|松开|慢慢|不断|自动).{0,8}(?:下滑|下落|下坠|往下[掉溜滑落])|滑到(?:底|最下)|往下溜"),
            new Cue("无法保持位置", "停不住|固定不住|锁不住|必须.{0,4}扶着|得一直.{0,5}(?:扶|托)着"),
            new Cue("回位异常", "弹不起来|弹不回|复不了位|回不到原位|不能复位|按.{0,4}陷进去"),
            new Cue("闭合冲击", "缓冲.{0,4}(?:没了|失效|坏了)|没(?:有)?(?:了)?缓冲|(?:猛地?|用力|突然|直接|砰).{0,6}(?:砸回|撞|摔上)|关得(?:特别|太|很)快"),
            new Cue("部件垂落", "(?:一头|一端|一边|杆|臂|链|绳|线|板).{0,6}(?:吊在|挂在半空|垂下来|耷拉|垂着|悬着)"),
            new Cue("连接松动", "(?:螺丝|螺栓|固定件|连接件|铰链|接头).{0,5}松了|一(?:拉|碰|推|扶)就晃"),
            new Cue("连接脱落", "(?:螺丝|螺栓|固定件|连接件|铰链|接头).{0,5}(?:掉了|脱落|脱出)"),
            new Cue("表面破损", "开了?.{0,3}(?:口子|裂口)|破了洞|破了.{0,2}口|裂了.{0,3}缝|起皮|脱胶|剥落"),
            new Cue("部件缺失", "(?:缺了?|少了?|没有?|丢了)(?:一?[个块只颗片])?(?:盖子|盖板|轮子|螺丝|护罩|挡板)"),
            new Cue("水温过高", "只出(?:烫|热)水|水.{0,6}(?:烫手|太烫|越来越热|特别烫)|(?:调|拧|转).{0,6}(?:冷|凉).{0,6}还[是很]烫"),
            new Cue("水温过低", "只出(?:凉|冷)水|水.{0,5}(?:是凉的|太凉|一直不热|越来越冷)|热水.{0,4}(?:不热|变凉)"),
            new Cue("出水微弱", "水(?:压|量|流).{0,4}(?:很小|太小|不足|很弱)|开到.{0,4}(?:才|只).{0,3}(?:点水|细水)"),
            new Cue("排水不畅", "排不(?:掉|出|下|走)(?:去)?水|水.{0,4}(?:下不去|排不掉|流不走|排不出|积在|漫出)|积着水|满出来了"),
            new Cue("排水倒流", "(?:污水|脏水|废水|水|泥).{0,10}(?:倒灌|反流|回涌|反到|往上冒)|往上冒.{0,2}泡"),
            new Cue("持续出水", "水一直流|水流不停|关不住水|关紧.{0,5}还.{0,4}(?:滴|流水)"),
            new Cue("残余滴流", "(?:关掉|关完|关紧|用完|拧到底|拧到头).{0,6}(?:还在滴|滴好久|滴个不停|一股细水)"),
            new Cue("无法打开", "(?:门|锁|盖子).{0,6}(?:没开|开不了|打不开|还扣着|还吸着)"),
            new Cue("无法合上", "合不上|关不严"), new Cue("无法锁扣", "扣不上"),
            new Cue("异常振动噪声", "嗡嗡响|震动厉害|剧烈振动|声音(?:特别|过|太)大|响得厉害")
    };

    // Record how the failure is triggered or mitigated, only alongside an observed effect.
    private static final Cue[] CONDITIONS = {
            new Cue("松手后", "松手|松开手|撒手"),
            new Cue("需手动控制", "(?:只能|必须|得|需要).{0,4}(?:用手|手动|手扶|自己拽|扶着|托着)"),
            new Cue("调冷后", "(?:调|转|拧).{0,4}(?:凉|冷)|往[凉冷].{0,5}(?:调|转|拧)"),
            new Cue("相邻处用水时", "(?:隔壁|旁边|相邻).{0,5}(?:冲|排|放|用)水|旁边.{0,3}冲东西时")
    };

    // A component can be implied by a synonym, but a symptom alone cannot identify the object.
    private static final Cue[] PARTS = {
            new Cue("防滑层", "防滑(?:胶|套|皮|条|垫|层)|包的.{0,2}胶皮"),
            new Cue("梯级", "梯子|下水梯|爬梯|踏棍|梯级|台阶|踏步"),
            new Cue("横杆", "横杆|横木|横杠"), new Cue("护栏", "护栏|栏杆"),
            new Cue("连接杆", "连杆|连接杆|铁臂|带关节的杆|支撑臂|拉杆"),
            new Cue("紧固件", "螺丝|螺栓|螺钉|固定件"), new Cue("把手", "把手|拉手"),
            new Cue("门扇", "门框|闭门器|开门|关门|这门|门上面|门关|门把|门板|门吸"),
            new Cue("挡板", "挡板|挡片|升降窗|玻璃板|防护板"), new Cue("通风柜", "排风柜|通风柜|抽风橱|通风橱"),
            new Cue("盖板", "沟盖|井盖|盖板|盖子"), new Cue("格栅", "格栅"),
            new Cue("金属板", "铁板|钢板|铝板"), new Cue("木板", "木板|木质板"),
            new Cue("排水沟", "水沟|排水槽|排水渠|明沟|暗沟"),
            new Cue("水槽", "清洗槽|洗涤槽|水斗|(?<!雨)(?<!排)水槽|洗手池|长池子|接水盘"),
            new Cue("龙头", "龙头|出水嘴"), new Cue("饮水设备", "饮水[机台点处]"),
            new Cue("空调", "空调"), new Cue("窗扇", "窗扇|窗户"), new Cue("座椅", "座椅|椅子"),
            new Cue("轮子", "轮子|脚轮|滚轮"), new Cue("排风装置", "排风|抽风机"),
            new Cue("淋浴", "淋浴|冲澡|花洒|喷头|洗澡"), new Cue("调温器", "混水阀|冷热调节|调温阀"),
            new Cue("控制键", "按键|键盘|开门键"), new Cue("升降架", "升降架|双杆架|晾晒架")
    };

    // Only fixed landmarks and relations. Avoid extracting arbitrary site names, codes or names of people.
    private static final Cue[] PLACES = {
            new Cue("阶梯教室", "阶梯教室|阶梯讲堂"), new Cue("花坛旁", adjacent("花坛")),
            new Cue("深水区", "深水[池区]"), new Cue("浅水区", "浅水[池区]"),
            new Cue("教练台", "教练台"), new Cue("后门", "后门|后出口"), new Cue("前门", "前门|前出口"),
            new Cue("窗边", "靠.{0,2}窗|临窗|[东南西北]窗"), new Cue("门边", "门边|门旁|门侧"),
            new Cue("门外", "门外"), new Cue("门内", "门内"), new Cue("实验室", "实验室"),
            new Cue("浴室", "浴室|浴区|淋浴间"), new Cue("内排", "里排|内排|靠里.{0,2}排"),
            new Cue("外排", "外排|靠外.{0,2}排"), new Cue("尽头", "尽头|最里面|最里头"),
            new Cue("车棚", "车棚|停车棚"), new Cue("操场侧", "(?:靠|临|朝)操场"),
            new Cue("靠墙", "靠墙|贴着围墙"), new Cue("弯道", "弯道|第一个弯"),
            new Cue("跑道", "跑道"), new Cue("终点附近", "终点"), new Cue("内圈", "内圈|内沿|第一道内侧"),
            new Cue("消防栓", "消防栓|消火栓"), new Cue("桥面", "桥面"),
            new Cue("桥头", "桥头|上桥前|桥.{0,4}这(?:一)?[头端]"), new Cue("栈道", "栈道"),
            new Cue("桥上", "上桥第|桥上"), new Cue("饮水点旁", adjacent("饮水[机台点处]")),
            new Cue("电梯旁", adjacent("电梯")), new Cue("打印机旁", adjacent("打印机|复印机"))
    };

    private static String adjacent(String object) {
        return "(?:靠近?|紧?挨着?|临)(?:" + object + ")|(?:" + object + ")(?:的?旁|对面|附近|边上)";
    }

    private static final Pattern LANDMARK = Pattern.compile(adjacent("饮水[机台点处]|电梯|打印机|复印机"));

    static String withoutLandmarks(String location) {
        return LANDMARK.matcher(location).replaceAll(" ");
    }

    private static final Pattern DENIED = Pattern.compile(
            "并未|未见|并没|没再|未再|不再|不会再|没有出现|没有发现|看不到|并无|未发生|"
            + "(?:没[有]?|未|无|不会|不曾|不)(?:再|发生|任何|明显|继续|自行|自己|向下|往下|往上|往前|往后){0,3}"
            + "(?:转|滚|下滑|下坠|下落|溜|翘|抬|晃|滑|撞|垂|掉了|脱|松|裂|破|过热|倒灌|回涌|漏|堵|积水|异响|异常|问题)|"
            + "恢复正常|已恢复|已经正常|排除|正常使用|并非|不是|曾经|此前|上回");

    // A step index is useful only with an explicit ladder/stair context. Exclude codes, levels
    // of severity and untyped numbers. A step never participates in a room or device comparison.
    private static final Pattern STEP = Pattern.compile("第" + DuplicateFeatures.NUMBER
            + "(?:级|阶)(?=$|[\\s,。和与或、]|的?(?:踏步|台阶|防滑|踏板|横杆|踩|有|松|会))");
    private static final Pattern STEPS = Pattern.compile("梯子|楼梯(?!附近|旁|边|口)|爬梯|下水梯|台阶|踏步");

    static CandidateSemantics extract(String location, String active) {
        var effects = new LinkedHashSet<String>();
        var parts = new LinkedHashSet<String>();
        var places = new LinkedHashSet<String>();
        var conditions = new LinkedHashSet<String>();
        var stepContext = new StringBuilder(location);
        for (String clause : active.split("\n")) {
            if (clause.isBlank() || DENIED.matcher(clause).find()) continue;
            collect(EFFECTS, clause, effects, 3);
            collect(CONDITIONS, clause, conditions, 2);
            collect(PARTS, clause, parts, 4);
            if (STEP.matcher(clause).find()) stepContext.append('\n').append(clause);
        }
        if (STEPS.matcher(stepContext).find()) {
            Integer step = DuplicateFeatures.unique(STEP, stepContext.toString(), m -> DuplicateFeatures.number(m.group(1)));
            if (step != null && step > 0 && step < 100) places.add("第" + step + "级踏步");
        }
        collect(PARTS, withoutLandmarks(location), parts, 4);
        collect(PLACES, location, places, 5);
        if (!effects.isEmpty()) parts.addAll(conditions);
        return new CandidateSemantics(String.join(" ", effects), String.join(" ", parts), String.join(" ", places));
    }

    private static void collect(Cue[] cues, String text, Set<String> labels, int limit) {
        for (var cue : cues) {
            if (labels.size() >= limit) return;
            if (cue.pattern.matcher(text).find()) labels.add(cue.label);
        }
    }
}
