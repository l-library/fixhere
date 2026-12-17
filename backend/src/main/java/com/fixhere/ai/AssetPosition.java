package com.fixhere.ai;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.fixhere.ai.DuplicateFeatures.NUMBER;
import static com.fixhere.ai.DuplicateFeatures.number;
import static com.fixhere.ai.DuplicateFeatures.unique;

/** Short, typed identifiers from the location, never arbitrary strings or numbers in the narrative. */
final class AssetPosition {
    private static final String START = "(?<![a-zA-Z0-9零〇一二三四五六七八九十百千万年月./-])";
    private static final String MACHINE =
            "打印机|复印机|洗衣机|烘干机|投影仪|吹风机|饮水机|自助机|充电桩|终端|设备|机柜";
    private static final Pattern BEFORE = Pattern.compile(START + NUMBER + "号(" + MACHINE + "|机)(?!房|楼|室|位)");
    private static final Pattern AFTER = Pattern.compile("(" + MACHINE + ")(?:编号[为是:]?|号为|第|(?=[0-9]{1,3}号))" + NUMBER
            + "号?(?=$|[,。;、]|旁|左|右|靠)");
    private static final Pattern STICKER = Pattern.compile("(?:标着|贴着|标有)" + NUMBER + "的?(?:滚筒|自助)?(" + MACHINE + ")");
    private static final Pattern UNIT = Pattern.compile("(?:第[0-9一二三四五六七八九十]{1,3}台|机器)[,。]?编号[:为]?"
            + NUMBER + "(?=$|[,。;、])");
    private static final Pattern SEAT = Pattern.compile(START + "(?:" + NUMBER + "(?:号?座)?[和与、])?"
            + NUMBER + "号?座(?!楼|位|椅|房|宿舍)");
    private static final Pattern STALL = Pattern.compile("(进门|门口|入口|最里面|倒数)(?:起|往里)?数?第?" + NUMBER + "[格间]");
    private static final Pattern UNCLEAR = Pattern.compile("或|附近|旁边的|大概|大约|疑似|不确定|记不清|可能|好像|不是|并非|[?？]|"
            + "[0-9一二三四五六七八九十]号?[、和与至到/-]第?[0-9一二三四五六七八九十]{1,3}号");
    private static final Pattern MULTIPLE = Pattern.compile("[0-9一二三四五六七八九十]号(?:机|设备|终端)?[、和与及至到/-]第?[0-9一二三四五六七八九十]");
    private static final Pattern REFERENCE = Pattern.compile(
            "(?:号(?:" + MACHINE + "|机)|号座)(?:的?旁|边上|对面|隔壁|附近|[左右]边那)|隔壁|旁边那|另一台");
    private static final Pattern MIDDLE = Pattern.compile("(?:正?中间|中部)(?:的?那?[台个根]|位置)");
    private static final Pattern OPPOSITE = Pattern.compile("正对(?:着)?(?:进?门|入口)|进门正对");
    private static final Pattern LEVEL_END = Pattern.compile("上端|下端|起步处|底端|顶端");
    // A hard conflict needs a shared subject and an explicit end. Travel and starting points alone do not qualify.
    private static final Pattern ENDPOINT = Pattern.compile(
            "([\\p{IsHan}A-Za-z0-9]{3,32}),(?:往[上下]走)?(?:[左右](?:手?边|侧))?最?([上下顶底])端"
            + "(?:转弯)?(?:平台|拐角|处)?");
    private static final Pattern INDIRECT_SUBJECT = Pattern.compile("旁|边上|对面|之间|和|与|以及|多个|另一|猜测|不记得");
    private static final Pattern EDGE = Pattern.compile("靠窗|窗边|窗旁|靠过道|临走道");
    private static final Pattern PRINT_POINT = Pattern.compile("打印角|打印点|文印点|复印点|文印室|打印室|文印中心");
    private static final Pattern BUILDING = Pattern.compile(
            "(?:^|[,。])([\\p{IsHan}A-Za-z0-9]{1,12}?(?<![0-9零一二三四五六七八九十])楼(?!梯|道)|[A-Za-z0-9]{1,3}[栋幢])");
    private static final Pattern LANE = Pattern.compile("第" + NUMBER + "(?:跑)?道");
    private static final Pattern BORDER = Pattern.compile("([内外])(?:侧|圈|沿)");
    private static final Pattern PAIRED_SEAT = Pattern.compile("(?:对面|旁边|相邻)的?" + NUMBER
            + "号?座[^\\n]{0,10}(?:一起|同时|也)(?:没电|断电|停电)");
    private static final Pattern GENERIC = Pattern.compile("(?:[东西南北左右](?:侧|边|面)|入口|出口|大厅|这里|那里|[0-9一二三四五六七八九十]+[楼层])+");

    private record Tag(String kind, int value) {
        String hint() { return kind.equals("机") ? value + "号机" : kind + value + "号"; }
    }

    private record Endpoint(UUID subject, boolean upper) {
        static Endpoint extract(String place) {
            var match = ENDPOINT.matcher(place);
            if (!match.matches()) return null;
            String name = match.group(1);
            if (GENERIC.matcher(name).matches() || LEVEL_END.matcher(name).find()
                    || INDIRECT_SUBJECT.matcher(name).find()) return null;
            return new Endpoint(key(name), match.group(2).equals("上") || match.group(2).equals("顶"));
        }
    }

    private record Seats(int first, int last) {
        String hint() { return first == last ? first + "座" : first + "座 " + last + "座"; }
        boolean disjoint(Seats other) {
            return first != other.first && first != other.last && last != other.first && last != other.last;
        }
    }

    private final Tag machine;
    private final Seats seats;
    private final Tag stall;
    private final Endpoint endpoint;
    private final String edge;
    private final String hint;
    private final UUID site;
    private final UUID printPoint;
    private final UUID building;
    private final Integer lane;
    private final String border;

    AssetPosition(String location) {
        String place = location.replaceAll("\\h+", "");
        building = unique(BUILDING, place, m -> key(m.group(1)));
        lane = unique(LANE, place, m -> number(m.group(1)));
        border = unique(BORDER, place, m -> m.group(1));
        boolean clear = !UNCLEAR.matcher(place).find() && !MULTIPLE.matcher(place).find()
                && !REFERENCE.matcher(place).find();
        endpoint = clear ? Endpoint.extract(place) : null;
        machine = clear ? machine(place) : null;
        seats = clear ? unique(SEAT, place, m -> {
            int last = number(m.group(2));
            int first = m.group(1) == null ? last : number(m.group(1));
            return first > 0 && last > 0 ? new Seats(Math.min(first, last), Math.max(first, last)) : null;
        }) : null;
        stall = clear && (place.contains("卫生间") || place.contains("厕所") || place.contains("洗手间"))
                ? unique(STALL, place, m -> number(m.group(2)) == 0 ? null
                        : new Tag(m.group(1).matches("最里面|倒数") ? "内起隔间" : "门起隔间", number(m.group(2)))) : null;
        edge = unique(EDGE, place, m -> m.group().contains("窗") ? "窗边" : "靠过道");
        String base = BEFORE.matcher(AFTER.matcher(place).replaceAll("")).replaceAll("");
        base = EDGE.matcher(base).replaceAll("").replaceAll("[,。;的]", "");
        site = machine == null || base.length() < 2 || base.contains("[已隐去]") || GENERIC.matcher(base).matches()
                ? null : key(base);
        printPoint = clear && edge != null && PRINT_POINT.matcher(base).find() && !base.contains("[已隐去]")
                ? key(base.replaceFirst("(?:那台|这台)$", "")) : null;

        StringBuilder words = new StringBuilder();
        if (machine != null) words.append(machine.hint()).append(' ');
        if (seats != null) words.append(seats.hint()).append(' ');
        if (stall != null) words.append(stall.hint()).append(' ');
        if (edge != null) words.append(edge).append(' ');
        if (MIDDLE.matcher(place).find()) words.append("中间 ");
        if (OPPOSITE.matcher(place).find()) words.append("正对入口 ");
        var end = LEVEL_END.matcher(place);
        if (end.find()) words.append(end.group().matches("下端|底端|起步处") ? "下端" : "上端");
        hint = words.toString().strip();
    }

    private static Tag machine(String place) {
        Tag found = null;
        for (var pattern : new Pattern[] { BEFORE, AFTER, STICKER, UNIT }) {
            var matcher = pattern.matcher(place);
            while (matcher.find()) {
                String kind = pattern == UNIT ? "机" : matcher.group(pattern == AFTER ? 1 : 2);
                int index = number(matcher.group(pattern == AFTER ? 2 : 1));
                Tag next = new Tag(kind, index);
                if (index <= 0 || found != null && !found.equals(next)) return null;
                found = next;
            }
        }
        return found;
    }

    String hint() { return hint; }

    private static UUID key(String text) {
        return UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8));
    }

    boolean compatibleScope(AssetPosition other) {
        return Objects.equals(building, other.building)
                && (lane == null || other.lane == null || lane.equals(other.lane))
                && (border == null || other.border == null || border.equals(other.border));
    }

    boolean differentBuildings(AssetPosition other) {
        return building != null && other.building != null && !building.equals(other.building);
    }

    boolean samePrintPoint(AssetPosition other) {
        return printPoint != null && printPoint.equals(other.printPoint) && edge.equals(other.edge);
    }

    boolean complementsPrinter(AssetPosition other) {
        return machine != null && other.machine == null && samePrintPoint(other);
    }

    boolean competingPrinter(AssetPosition other) {
        return machine != null && other.machine != null && machine.value != other.machine.value && samePrintPoint(other);
    }

    boolean consistentPrintNumber(String active) {
        if (printPoint == null) return false;
        if (!BEFORE.matcher(active).find() && !AFTER.matcher(active).find()
                && !UNIT.matcher(active).find() && !STICKER.matcher(active).find()) return true;
        Tag mentioned = machine(active);
        return machine != null && mentioned != null && machine.value == mentioned.value;
    }

    boolean sameStall(AssetPosition other) {
        return stall != null && stall.equals(other.stall);
    }

    // The second seat must itself be described as losing power at the same time.
    String sharedPowerSeats(String active) {
        if (seats == null) return "";
        if (seats.first != seats.last) return seats.hint();
        Integer next = unique(PAIRED_SEAT, active, m -> number(m.group(1)));
        if (next == null || next <= 0 || next == seats.first) return "";
        return new Seats(Math.min(seats.first, next), Math.max(seats.first, next)).hint();
    }

    boolean conflictsWith(AssetPosition other) {
        if (endpoint != null && other.endpoint != null && endpoint.subject.equals(other.endpoint.subject)
                && endpoint.upper != other.endpoint.upper) return true;
        if (seats != null && other.seats != null && seats.disjoint(other.seats)) return true;
        if (stall != null && other.stall != null && stall.kind.equals(other.stall.kind)
                && stall.value != other.stall.value) return true;
        if (machine == null || other.machine == null) return false;
        if (machine.kind.equals(other.machine.kind) || machine.kind.equals("机") || other.machine.kind.equals("机")) {
            return machine.value != other.machine.value;
        }
        return machine.kind.equals("洗衣机") && other.machine.kind.equals("烘干机")
                || machine.kind.equals("烘干机") && other.machine.kind.equals("洗衣机");
    }

    boolean sameMachine(AssetPosition other) {
        return machine != null && machine.equals(other.machine) && site != null && site.equals(other.site)
                && (edge == null || other.edge == null || edge.equals(other.edge));
    }
}
