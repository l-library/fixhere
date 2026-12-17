package com.fixhere.ai;

import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Compare places locally. Never include an arbitrary landmark in a candidate hint. */
final class PlaceEvidence {
    private static final String NOT_COUNTING = "(?![往向到至]|(?:开始)?[数起])";
    private static final Pattern AMBIGUOUS = Pattern.compile("或|以及|和另|多个|不确定|附近|记不清|[?？]");
    private static final Pattern TENTATIVE = Pattern.compile("不确定|记不清|可能|好像|不记得|大概|猜测|[?？]");
    private static final Pattern OTHER_NUMBER = Pattern.compile("[零一二三四五六七八九十0-9]+(?:号|个|台|只|盏|扇|排|室|座)");
    private static final Pattern LANDMARK = Pattern.compile("入口|出口|内侧|外侧|门[里外前后口]|旁|尽头|角落|上方|下方|墙边");
    private static final Pattern FIXTURE = Pattern.compile("储物柜|玻璃门|吹风机|饮水机|灯|水槽|洗手池");
    private static final Pattern GENERIC = Pattern.compile(
            "(?:入口|走廊|楼梯|楼上|楼下|这里|那里|旁边|角落|大厅|室内|室外|饮水机|吹风机|玻璃门|水槽|灯|空调|卫生间|上方)+");

    enum Part {
        FLOOR("(?<![0-9])第?(地下|负)?([0-9]{1,2}|[一二三四五六七八九]?十[一二三四五六七八九]?|[一二三四五六七八九])[层楼]"),
        SIDE("(?<![往向到至])靠?([左右])(?:手?边|侧|端|(?=上方|下方|灯)|(?<=靠[左右]))" + NOT_COUNTING),
        BEARING("(?<![往向到至])([东南西北])(?:边|面|侧|头)" + NOT_COUNTING),
        GATE("([东南西北])门"),
        ZONE("([东南西北])区"),
        ROOM("(?<![a-zA-Z0-9])([0-9]{3,4})(?=(?:大|阶梯)?教室|会议室|宿舍|室|房|门[口外内]|[前后]门)"
                + "|(?:^|(?<=教室|会议室|宿舍|楼|层))([0-9]{3,4})(?=$|[,。])");

        final Pattern pattern;

        Part(String expression) {
            pattern = Pattern.compile(expression);
        }

        String value(Matcher match) {
            if (this == FLOOR) return (match.group(1) == null ? "" : "-") + DuplicateFeatures.number(match.group(2));
            if (this == ROOM && match.group(1) == null) return match.group(2);
            return match.group(1);
        }
    }

    private final EnumMap<Part, String> details = new EnumMap<>(Part.class);
    private final UUID site;
    private final boolean relativeSide;

    PlaceEvidence(String location, String description) {
        // A counting origin is not a physical side. DuplicateFeatures compares ordinals separately.
        String place = withoutOrdinals(location);
        relativeSide = ReferenceEvidence.FRAME.matcher(place).find();
        String extra = withoutOrdinals(description);
        boolean tentative = TENTATIVE.matcher(place).find();
        boolean ambiguous = tentative || place.contains("[已隐去]") || AMBIGUOUS.matcher(place + "\n" + extra).find()
                || OTHER_NUMBER.matcher(extra).find();
        for (var part : Part.values()) {
            String source = part == Part.ROOM ? DuplicateFeatures.withoutPoleTags(place) : place;
            String value = DuplicateFeatures.unique(part.pattern, source, part::value);
            if (value != null && !tentative) details.put(part, value);
            else if (part.pattern.matcher(source).find()) ambiguous = true;
            // A direction in the narrative can refer to a different fixture or to motion.
            if (part.pattern.matcher(extra).find()) ambiguous = true;
        }
        String name = canonical(place);
        // Keep an opaque equality key only. Unrecognized landmarks remain distinct.
        site = ambiguous || !hasSpecificPosition(name) || name.length() < 2 || GENERIC.matcher(name).matches()
                ? null : UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    private boolean hasSpecificPosition(String name) {
        return details.containsKey(Part.ROOM) || details.containsKey(Part.GATE)
                || details.containsKey(Part.SIDE) || details.containsKey(Part.BEARING)
                || LANDMARK.matcher(name).find() || details.containsKey(Part.FLOOR) && FIXTURE.matcher(name).find();
    }

    private static String withoutOrdinals(String value) {
        return DuplicateFeatures.ORDINAL.matcher(value.replaceAll("\\h+", "")).replaceAll("");
    }

    private static String canonical(String place) {
        String value = Part.FLOOR.pattern.matcher(place).replaceAll("");
        value = Part.SIDE.pattern.matcher(value).replaceAll("");
        value = Part.BEARING.pattern.matcher(value).replaceAll("")
                .replace("的", "").replace("那台", "")
                .replace("门口", "入口").replace("干发器", "吹风机").replace("电吹风", "吹风机")
                .replace("墙角", "角落").replace("售票窗口旁", "售票处")
                .replace("池子", "水槽").replace("水池", "水槽")
                .replace("水槽底下", "水槽").replace("水槽下方", "水槽")
                .replace("射灯", "灯").replace("储物柜区", "储物柜")
                .replace("储物柜柜子", "储物柜").replace("储物柜柜门", "储物柜");
        return value.equals("柜子") ? "储物柜" : value;
    }

    boolean conflictsWith(PlaceEvidence other) {
        for (var part : details.keySet()) {
            // Keep the observed side. Only ReferenceEvidence can veto a viewer-relative side.
            if (part == Part.SIDE && (relativeSide || other.relativeSide)) continue;
            if (other.details.containsKey(part) && !details.get(part).equals(other.details.get(part))) return true;
        }
        return false;
    }

    boolean sameSite(PlaceEvidence other) {
        return site != null && site.equals(other.site) && details.equals(other.details);
    }

    boolean sameRoomSide(PlaceEvidence other) {
        return details.containsKey(Part.ROOM) && details.containsKey(Part.SIDE)
                && details.get(Part.ROOM).equals(other.details.get(Part.ROOM))
                && details.get(Part.SIDE).equals(other.details.get(Part.SIDE));
    }

    boolean shares(PlaceEvidence other, Part key) {
        return details.containsKey(key) && details.get(key).equals(other.details.get(key));
    }

    String hint() {
        var words = new StringBuilder();
        if (details.containsKey(Part.ROOM)) words.append(details.get(Part.ROOM)).append("室 ");
        if (details.containsKey(Part.SIDE)) words.append(details.get(Part.SIDE)).append("侧 ");
        if (details.containsKey(Part.BEARING)) words.append(details.get(Part.BEARING)).append("侧");
        return words.toString().strip();
    }
}
