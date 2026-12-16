package com.fixhere.ai;

import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded facts extracted from redacted text. Never retain the underlying report or location. */
public final class DuplicateFeatures {
    private static final String DIGITS = "零一二三四五六七八九";
    private static final String NUMBER = "([0-9]{1,3}|[一二三四五六七八九]?十[一二三四五六七八九]?|[一二三四五六七八九])";
    private static final Pattern ORDINAL = Pattern.compile(
            "(?:从|自)?([左右])(?:边|侧)?(?:数|起)(?:第)?" + NUMBER + "(个|只|盏|张|扇|台|座)");
    private static final Pattern ROW = Pattern.compile("最后一排|末排|首排|(?:第|(?<=[数起]))" + NUMBER + "排");
    private static final int ROW_CONTEXT = 40;
    private static final String DIRECTION = "[前后左右东南西北]";
    private static final String TOWARD = "[往向到至]" + DIRECTION + "[面边侧方]?";
    private static final Pattern ROW_ORIGIN = Pattern.compile(
            "(?:[从自由]?(" + DIRECTION + ")[面边侧方]?(?:" + TOWARD + "(?:开始)?[数起]?|(?:开始)?[数起])|倒数)$");
    // A leftover counting cue means we missed the origin, e.g. the “南” in “从门口往南数” is a destination.
    private static final Pattern UNPARSED_ORIGIN = Pattern.compile(
            "(?:[数起往向到至]|(?:开始|起点|数起)的?|(?:从|由|自(?!习))[^，,。;；!?！？排\\r\\n]*)$");
    private static final Pattern POLE = Pattern.compile("(?:路灯杆?|灯杆)(?:编号)?" + NUMBER + "号");
    private static final Pattern TAP_DRY = Pattern.compile(
            "龙头(?:并)?(?:没有|没|不|未)(?:再)?(?:漏|滴水|渗水)|(?:不是|并非)水?龙头(?:漏水|滴水|渗水)");
    private static final Pattern TAP_LEAK = Pattern.compile(
            "龙头(?:已经|关了|关紧后?|关闭后?)?(?:还在|还|在|一直|仍然|也)?(?:漏水|滴水|渗水)");
    private static final Pattern PIPE_LEAK = Pattern.compile(
            "(?:水管|管道)(?:接口|接头)?(?:在|一直)?(?:漏水|滴水|渗水)|(?:漏水|滴水|渗水)的是(?:下方|下面|底下)?的?(?:水管|管道)");
    private static final Pattern STATION = Pattern.compile(
            NUMBER + "[楼层]([东南西北]门)([内外]?)(?:饮水台|饮水处|饮水点)(?:[左右](?:侧|边|手边))?");
    private static final Pattern SIDE = Pattern.compile("([左右])(?:侧|边|手边)");
    private static final Pattern STUCK = Pattern.compile("(?:龙头|开关)(?:已经|完全)?(?:卡死|卡住|拧不动|转不动|打不开)");
    private static final Pattern NO_FLOW = Pattern.compile("出不了水|接不到水|不出水|无法出水|没有水流出");
    private static final Pattern OTHER_FAULT = Pattern.compile(
            "电源|灯|照明|空调|风扇|热水|冷水|冷热|不是|并非|不再|正常|恢复|修好|排除|没发现|未发现");

    private record Ordinal(String direction, int number, String unit) {}
    private record Row(String origin, int number) {
        static Row parse(String text, Matcher match) {
            int start = match.start();
            int context = Math.max(0, start - ROW_CONTEXT);
            var prefix = ROW_ORIGIN.matcher(text).region(context, start);
            String direction = "";
            if (prefix.find()) {
                direction = prefix.group(1) == null ? "后" : prefix.group(1);
                start = prefix.start();
            }
            if (UNPARSED_ORIGIN.matcher(text).region(context, start).find()) return null;
            int index = switch (match.group()) {
                case "首排" -> 1;
                case "末排", "最后一排" -> -1;
                default -> DuplicateFeatures.number(match.group(1));
            };
            return new Row(direction, index);
        }

        boolean conflictsWith(Row other) {
            // Without a row count, opposite origins cannot be converted to a common index.
            if (!origin.equals(other.origin) || number == other.number) return false;
            // A numbered row can itself be the last row. Preserve only the first/last distinction.
            if (number == -1 || other.number == -1) return number == 1 || other.number == 1;
            return true;
        }

        String hint() {
            if (number == -1) return "末排";
            return (origin.isEmpty() ? "" : "从" + origin + "数") + "第" + number + "排";
        }
    }

    private record Outlet(int floor, String gate, String position, String side) {
        boolean conflictsWith(Outlet other) {
            return floor != other.floor || !gate.equals(other.gate) || !side.equals(other.side)
                    || (!position.isEmpty() && !other.position.isEmpty() && !position.equals(other.position));
        }
    }
    private enum Leak { TAP, PIPE_NOT_TAP, UNKNOWN }

    private final Ordinal ordinal;
    private final Row row;
    private final Integer pole;
    private final Leak leak;
    private final Outlet outlet;

    public DuplicateFeatures(String description, String location) {
        String text = location + "，" + description;
        ordinal = unique(ORDINAL, text, m -> new Ordinal(m.group(1), number(m.group(2)), m.group(3)));
        String compact = text.replaceAll("[ \\t]+", "");
        row = unique(ROW, compact, m -> Row.parse(compact, m));
        pole = unique(POLE, text, m -> number(m.group(1)));
        leak = leakSource(description);
        var station = STATION.matcher(location);
        String side = unique(SIDE, text, m -> m.group(1));
        outlet = side != null && station.matches() && STUCK.matcher(description).find()
                && NO_FLOW.matcher(description).find() && !OTHER_FAULT.matcher(description).find()
                ? new Outlet(number(station.group(1)), station.group(2), station.group(3), side) : null;
    }

    private static Leak leakSource(String fault) {
        if (fault.contains("排除") || fault.contains("没发现") || fault.contains("未发现")
                || fault.contains("没有发现") || fault.contains("怀疑")) return Leak.UNKNOWN;
        var denied = TAP_DRY.matcher(fault);
        if (denied.find()) {
            return PIPE_LEAK.matcher(fault).find() && !TAP_LEAK.matcher(denied.replaceAll(" ")).find()
                    ? Leak.PIPE_NOT_TAP : Leak.UNKNOWN;
        }
        if (fault.contains("不是") || fault.contains("并非")) return Leak.UNKNOWN;
        return TAP_LEAK.matcher(fault).find() ? Leak.TAP : Leak.UNKNOWN;
    }

    // A description mentioning several different fixtures is insufficient for a hard decision.
    private static <T> T unique(Pattern pattern, String text, Function<Matcher, T> extract) {
        var matcher = pattern.matcher(text);
        T value = null;
        while (matcher.find()) {
            T next = extract.apply(matcher);
            if (next == null || value != null && !value.equals(next)) return null;
            value = next;
        }
        return value;
    }

    private static int number(String value) {
        if (Character.isDigit(value.charAt(0))) return Integer.parseInt(value);
        int ten = value.indexOf('十');
        if (ten < 0) return DIGITS.indexOf(value);
        int tens = ten == 0 ? 1 : DIGITS.indexOf(value.charAt(0));
        return 10 * tens + (ten + 1 == value.length() ? 0 : DIGITS.indexOf(value.charAt(ten + 1)));
    }

    boolean conflictsWith(DuplicateFeatures other) {
        if (ordinal != null && other.ordinal != null && ordinal.direction.equals(other.ordinal.direction)
                && ordinal.unit.equals(other.ordinal.unit) && ordinal.number != other.ordinal.number) return true;
        if (row != null && other.row != null && row.conflictsWith(other.row)) return true;
        if (pole != null && other.pole != null && !pole.equals(other.pole)) return true;
        if (leak != Leak.UNKNOWN && other.leak != Leak.UNKNOWN && leak != other.leak) return true;
        return outlet != null && other.outlet != null && outlet.conflictsWith(other.outlet);
    }

    boolean sameStuckOutlet(DuplicateFeatures other) {
        return outlet != null && outlet.equals(other.outlet) && !conflictsWith(other);
    }

    public String faultHint() {
        if (outlet != null) return "饮水台开关卡住 无法出水";
        return switch (leak) {
            case TAP -> "龙头漏水";
            case PIPE_NOT_TAP -> "龙头未漏水 管道漏水";
            case UNKNOWN -> "";
        };
    }

    public String placeHint() {
        var words = new StringBuilder();
        if (ordinal != null) words.append("从").append(ordinal.direction).append("数第")
                .append(ordinal.number).append(ordinal.unit).append(' ');
        if (row != null) words.append(row.hint()).append(' ');
        if (pole != null) words.append("灯杆").append(pole).append("号 ");
        if (outlet != null) words.append(outlet.side).append("侧");
        return words.toString().strip();
    }
}
