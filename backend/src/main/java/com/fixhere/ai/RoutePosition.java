package com.fixhere.ai;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.fixhere.ai.DuplicateFeatures.NUMBER;
import static com.fixhere.ai.DuplicateFeatures.number;
import static com.fixhere.ai.DuplicateFeatures.unique;

/** Direction of travel is distinct from left/right on the structure. Endpoint names stay local. */
record RoutePosition(UUID start, UUID end, int board, boolean atEntrance) {
    private static final String NAME = "([\\p{IsHan}]{2,12}?)";
    private static final Pattern ROUTE = Pattern.compile(
            "(?:^|[,。;])(?:从|由)?" + NAME + "(?:出来|出发)?(?:往|朝|走向|通往)" + NAME
                    + "(?=方向|走|去|上桥|上木桥|[,。;]|$)");
    private static final Pattern BOARD = Pattern.compile("第" + NUMBER + "块(?:木|桥面|踏|铺)?板");
    private static final Pattern ENTRANCE = Pattern.compile("刚(?:走)?上(?:木|人行)?桥|桥头|桥的?入口");
    private static final Pattern FROM_BRIDGE = Pattern.compile("上(?:木|人行)?桥(?:后|数)?第");
    private static final Pattern JOURNEY = Pattern.compile(
            "^(?:从|由)?" + NAME + "(?:出来|出发)?(?:往|朝|走向|通往|到)" + NAME
            + "(?:方向|走|去|的[\\p{IsHan}]{1,6})?[,，]([^,，。]{1,40})$");
    private static final Pattern APPROACH = Pattern.compile("(?:正要|刚要|准备)(?:进入|上|进)|(?:进入|上).{1,5}前");
    private static final Pattern LEAVE = Pattern.compile("刚(?:走)?出|刚下|刚?过了|穿过|离开");
    private static final Pattern CROSSING = Pattern.compile("桥|廊|隧道|栈道|通道|楼梯|人行道|斑马线");
    private static final Pattern UNSURE = Pattern.compile(
            "不确定|记不清|可能|好像|大约|大概|或|不是|并非|反向|往返|倒数|中间|桥中|[?？]|\\[已隐去]|"
            + "共|只有|合计|全长|总计|总数|正中|板.{0,5}(?:没|未|不再|正常|完好|已修)|"
            + "第[0-9一二三四五六七八九十]+块?[和与、至到]|[和与、]第[0-9一二三四五六七八九十]+块");

    static RoutePosition extract(String location, String description) {
        String place = location.replaceAll("\\h+", "");
        String text = place + "\n" + description.replaceAll("\\h+", "");
        if (!place.contains("桥") || UNSURE.matcher(text).find()) return null;
        var route = ROUTE.matcher(place);
        if (!route.find()) return null;
        String from = route.group(1);
        String to = route.group(2);
        if (from.equals(to) || route.find()) return null;
        boolean entry = ENTRANCE.matcher(text).find();
        if (!entry && !FROM_BRIDGE.matcher(text).find()) return null;
        Integer index = unique(BOARD, text, m -> number(m.group(1)));
        if (index == null || index <= 0) return null;
        return new RoutePosition(key(from), key(to), index, entry);
    }

    private static UUID key(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    // Two named ends alone say nothing about the structure or the fixture along a route.
    record Journey(UUID near, UUID far, String crossing) {
        static Journey extract(String place) {
            var match = JOURNEY.matcher(place);
            if (!match.matches() || UNSURE.matcher(place).find()) return null;
            String from = match.group(1), to = match.group(2), tail = match.group(3);
            if (from.equals(to) || from.contains(to) || to.contains(from)) return null;
            boolean start = APPROACH.matcher(tail).find() || namedEnd(tail, from);
            boolean end = LEAVE.matcher(tail).find() || namedEnd(tail, to);
            if (start == end) return null;
            String crossing = unique(CROSSING, place.substring(match.end(2)), m -> m.group());
            return start ? new Journey(key(from), key(to), crossing) : new Journey(key(to), key(from), crossing);
        }

        private static boolean namedEnd(String text, String name) {
            return text.contains(name + "这头") || text.contains(name + "这一头")
                    || text.contains(name + "一端") || text.contains(name + "一头");
        }

        String compare(Journey other) {
            if (other == null || crossing == null || !crossing.equals(other.crossing)) return "";
            if (equals(other)) return "路线同端 ";
            return near.equals(other.far) && far.equals(other.near) ? "路线异端 " : "";
        }
    }

    boolean conflictsWith(RoutePosition other) {
        if (start.equals(other.start) && end.equals(other.end)) return board != other.board;
        // Reversing an itinerary alone cannot identify a board in the middle of a span.
        return (atEntrance || other.atEntrance) && board == other.board
                && start.equals(other.end) && end.equals(other.start);
    }

    String hint() {
        return "上桥起数第" + board + "块板";
    }
}
