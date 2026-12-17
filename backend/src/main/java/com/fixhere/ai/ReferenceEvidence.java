package com.fixhere.ai;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Compare references locally. No name, arbitrary code, fragment or hash is a prompt field.
 * Lexical overlap and an untyped number are weak observations, never proof of identity.
 */
final class ReferenceEvidence {
    private static final Pattern UNSURE = Pattern.compile(
            "可能|疑似|大概|好像|不确定|记不清|不清楚|不记得|忘了|看不清|猜|或|[?？]|不是|并非|\\[已隐去]");
    private static final Pattern INDIRECT = Pattern.compile(
            "旁边|对面|隔壁|另一|附近|之间|相邻|改为|旧号|原号|原来|前面|后面|[、/至~—]|\\d[-到和与及]\\d");
    private static final Pattern CODE = Pattern.compile(
            "(?<![a-zA-Z0-9_./-])([a-zA-Z]{1,3})-?([0-9]{1,3})(?![a-zA-Z0-9_./-]|号?[层楼栋室房年月日])");
    private static final Pattern KIND = Pattern.compile("(设备|机位|工位|座位|终端|机柜|柜)(?:编号|号|编码)[:为是]?$");
    private static final Pattern LABEL = Pattern.compile("(?:贴纸|标签|标牌|标记|铭牌)[:为是]?$");
    private static final Pattern BARE = Pattern.compile("(?:^|[,，。]|[边侧排区层楼室桌位])$");
    private static final String UNIT = "([台个套组架座扇])";
    private static final Pattern CENTER = Pattern.compile(
            "(?<![第0-9一二三四五六七八九十])" + DuplicateFeatures.NUMBER + UNIT
            + "([\\p{IsHan}]{2,12}?)的?(?:正?中间|居中)(?:的?[那这一])?\\2(?=[,，。]|$)");
    private static final Pattern EDGE = Pattern.compile(
            "(?:第[一1]|最后[一1])" + UNIT + "([\\p{IsHan}]{2,12})(?=[,，。]|$)");
    static final Pattern FRAME = Pattern.compile(
            "(面向|面对|朝着|背向|背对|背靠)着?([\\p{IsHan}]{1,12}?)(?:看过去|时|的)?([左右])(?:手边|手侧|边|侧)");
    private static final Pattern NUMBER = Pattern.compile(
            "(?:贴着|标着|编号|贴纸(?:是)?|标有)[:为是]?([0-9]{1,3})(?![a-zA-Z0-9年月日])"
            + "|(?<![a-zA-Z0-9零〇一二三四五六七八九十年月./-])" + DuplicateFeatures.NUMBER
            + "(?:号(?!楼|房|栋|室|线|口令|[0-9])|口(?=$|[,。\\s]))");
    private static final Pattern NON_ASSET = Pattern.compile(
            "工单|订单|学号|电话|日期|票号|取件|取餐|验证码|密码|序列号|[0-9零一二三四五六七八九十]号.{0,8}(?:旁|附近|对面)");
    private static final Pattern NUMBERED_OBJECT = Pattern.compile(
            DuplicateFeatures.NUMBER + "号([\\p{IsHan}]{2,12})(?=[,，。]|$)");
    private static final Pattern NON_NAME = Pattern.compile(
            "[0-9零一二三四五六七八九十]+[楼层排栋号座室]|[东西南北左右]手?[侧边方]|门口|入口|出口|"
            + "(?:设备|机位|工位|座位|机柜|柜|终端)(?:编号|编码)|"
            + "旁边|边上|里面|外面|中间|隔壁|对面|附近|靠近|[那这的从往向到第]");
    private static final Pattern WORD = Pattern.compile("(?=([\\p{IsHan}]{3}))");
    private static final Pattern FIRST = Pattern.compile(
            "(?:第[一1]|头一|最近的?[一1])([盏台扇块座根套架])([\\p{IsHan}]{2,12}?)"
            + "(?=$|[\\s.,，。;；]|偶尔|总是|间歇|时不时|反复|一直|有时|突然|开始)");
    private static final Pattern OTHER = Pattern.compile("第[二三四五六七八九十2-9][盏台扇块座根套架]|另一[个盏台扇块座根套架]");
    private static final Pattern SEGMENT = Pattern.compile("[\\p{IsHan}]{3,}");
    private static final Pattern ENTRANCE = Pattern.compile("([前后东南西北])(?:门|出口|入口)");
    private static final Pattern DISPLAY_VALUE = Pattern.compile(
            "(?:停在|定格在|卡在|最后(?:一个|一条|显示的)?[是为])[:：]?([A-Za-z]{1,3}[0-9]{1,3})(?![a-zA-Z0-9_./-])");
    private static final Pattern UNRELIABLE_DISPLAY = Pattern.compile(
            "没(?:有)?停在|并未|未曾|没再|已恢复|恢复正常|(?:屏幕?|号码|显示).{0,4}正常|不再|换了|另一[个台块]|[?？]");
    private static final Pattern ROOM = Pattern.compile(
            "(?<![a-zA-Z0-9])([1-9][0-9]{2,3})(?=室|房|教室|[前后]门|[前后]排|[,，。]|$)");
    private static final Pattern MULTIPLE = Pattern.compile(
            "(?:[2-9二两三四五六七八九十几多]|[1-9][0-9]+)(?:台|个|套|架|扇|块|盏|张)|一排|多个");

    private record Code(String kind, String prefix, int index, boolean sticker, boolean standalone) {
        boolean comparable(Code other) {
            return prefix.equals(other.prefix) && (kind.isEmpty() || other.kind.isEmpty() || kind.equals(other.kind));
        }
    }

    private record GroupPosition(UUID object, boolean center) {
        static GroupPosition extract(String place) {
            var middle = DuplicateFeatures.unique(CENTER, place, m -> {
                int size = DuplicateFeatures.number(m.group(1));
                return size >= 3 && size % 2 != 0
                        ? new GroupPosition(key(m.group(2) + IncidentEvidence.canonicalNoun(m.group(3))), true) : null;
            });
            var edge = DuplicateFeatures.unique(EDGE, place, m ->
                    new GroupPosition(key(m.group(1) + IncidentEvidence.canonicalNoun(m.group(2))), false));
            return middle == null ? edge : edge == null ? middle : null;
        }
    }

    private record Frame(UUID landmark, boolean facingAway, boolean right) {
        boolean sameSide(Frame other) {
            return (facingAway ^ right) == (other.facingAway ^ other.right);
        }
    }

    private final Code code;
    private final GroupPosition group;
    private final Integer number;
    private final UUID numberedObject;
    private final Frame frame;
    private final RoutePosition.Journey journey;
    private final Set<UUID> words = new HashSet<>();
    private final Set<UUID> names = new HashSet<>();
    private final UUID first;
    private final String entrance;
    private final UUID reading;
    private final boolean ambiguousTarget;
    private final Set<UUID> venues = new HashSet<>();
    private final String room;

    ReferenceEvidence(String location, String description) {
        String place = location.replaceAll("\\h+", "");
        boolean unclear = UNSURE.matcher(place).find();
        journey = unclear ? null : RoutePosition.Journey.extract(place);
        frame = unclear ? null : DuplicateFeatures.unique(FRAME, place, m ->
                new Frame(key(m.group(2)), m.group(1).startsWith("背"), m.group(3).equals("右")));
        boolean direct = !unclear && !INDIRECT.matcher(place).find();
        reading = unclear || UNSURE.matcher(description).find() || UNRELIABLE_DISPLAY.matcher(description).find()
                ? null : reading(description);
        Code located = direct ? code(place) : null;
        var mentioned = CODE.matcher(description);
        while (located != null && mentioned.find()) {
            // A stalled display value and a physical asset tag belong to different namespaces.
            if (reading != null && reading.equals(key(mentioned.group()))) continue;
            if (!located.prefix.equalsIgnoreCase(mentioned.group(1))
                    || located.index != Integer.parseInt(mentioned.group(2))) located = null;
        }
        code = located;
        group = direct ? GroupPosition.extract(place) : null;
        String text = place + "\n" + description;
        entrance = UNSURE.matcher(text).find() ? null : DuplicateFeatures.unique(ENTRANCE, text, m -> m.group(1));
        room = DuplicateFeatures.unique(ROOM, place, m -> m.group(1));
        first = journey == null || OTHER.matcher(text).find() || UNSURE.matcher(description).find()
                ? null : DuplicateFeatures.unique(FIRST, text, m -> key(m.group(1) + m.group(2)));
        number = unclear || UNSURE.matcher(description).find() || INDIRECT.matcher(text).find() || NON_ASSET.matcher(text).find()
                ? null : DuplicateFeatures.unique(NUMBER, text, m ->
                    DuplicateFeatures.number(m.group(1) != null ? m.group(1) : m.group(2)));
        numberedObject = number == null ? null : DuplicateFeatures.unique(NUMBERED_OBJECT, place,
                m -> key(IncidentEvidence.canonicalNoun(m.group(2))));
        ambiguousTarget = unclear || MULTIPLE.matcher(place).find()
                || code == null && CODE.matcher(place).find()
                || number == null && NUMBER.matcher(place).find()
                || entrance == null && ENTRANCE.matcher(place).find();
        if (unclear) return;
        String normalized = NON_NAME.matcher(place).replaceAll(" ");
        var segments = SEGMENT.matcher(normalized);
        while (segments.find() && names.size() < 16) names.add(key(segments.group()));
        var venuesInPlace = SEGMENT.matcher(NON_NAME.matcher(ENTRANCE.matcher(place).replaceAll(" ")).replaceAll(" "));
        while (venuesInPlace.find() && venues.size() < 16) venues.add(key(venuesInPlace.group()));
        var matcher = WORD.matcher(normalized);
        while (matcher.find() && words.size() < 64) {
            words.add(key(matcher.group(1)));
        }
    }

    // Compare only one explicitly stated stalled reading. Never send its value or digest.
    private static UUID reading(String text) {
        var value = DISPLAY_VALUE.matcher(text);
        if (!value.find()) return null;
        var token = CODE.matcher(text);
        if (!token.find() || token.start() != value.start(1) || token.find()) return null;
        return key(value.group(1));
    }

    private static UUID key(String text) {
        return UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8));
    }

    private static Code code(String place) {
        var tag = CODE.matcher(place);
        if (!tag.find() || place.substring(tag.end()).matches("^(?:号)?(?:旁|边|附近|[左右]侧|以[前后]).*")) return null;
        String before = place.substring(0, tag.start());
        var kind = KIND.matcher(before);
        var value = new Code(kind.find() ? kind.group(1) : "", tag.group(1).toUpperCase(Locale.ROOT),
                Integer.parseInt(tag.group(2)), LABEL.matcher(before).find(),
                tag.end() == place.length() && BARE.matcher(before).find());
        return tag.find() || value.index == 0 ? null : value;
    }

    boolean conflictsWith(ReferenceEvidence other, boolean sharedFloor, boolean sharedScope) {
        if (frame != null && other.frame != null && frame.landmark.equals(other.frame.landmark)
                && frame.facingAway == other.frame.facingAway && frame.right != other.frame.right) return true;
        if (sharedFloor && group != null && other.group != null && group.object.equals(other.group.object)
                && group.center != other.group.center) return true;
        if (code == null || other.code == null || !code.prefix.equals(other.code.prefix)
                || code.index == other.code.index) return false;
        if (!code.kind.isEmpty() && code.kind.equals(other.code.kind)) return true;
        // An untyped code only disambiguates an explicit label within a known local namespace.
        return sharedScope && (code.sticker && other.code.standalone || other.code.sticker && code.standalone);
    }

    boolean compatibleView(ReferenceEvidence other) {
        if (frame == null) return other.frame == null || !other.frame.facingAway;
        return other.frame == null ? !frame.facingAway : frame.equals(other.frame);
    }

    boolean sameLocator(ReferenceEvidence other, boolean sameFloor, boolean sameNamedPoint) {
        if (journey != null || other.journey != null) {
            return journey != null && journey.crossing() != null && journey.equals(other.journey)
                    && first != null && first.equals(other.first);
        }
        if (!sameNamedPoint && !(sameFloor && !Collections.disjoint(names, other.names))) return false;
        if (code != null || other.code != null) {
            return code != null && other.code != null && !code.kind.isEmpty() && code.kind.equals(other.code.kind)
                    && code.prefix.equals(other.code.prefix) && code.index == other.code.index;
        }
        return number != null && number > 0 && number.equals(other.number)
                && Objects.equals(numberedObject, other.numberedObject);
    }

    // Require matching references before supplementing an uncertain answer. A missing
    // reference does not veto an independent selection made by the provider.
    private boolean compatibleTarget(ReferenceEvidence other) {
        return !ambiguousTarget && !other.ambiguousTarget && Objects.equals(code, other.code)
                && Objects.equals(number, other.number) && Objects.equals(numberedObject, other.numberedObject)
                && Objects.equals(entrance, other.entrance);
    }

    boolean sameEntrance(ReferenceEvidence other) {
        return entrance != null && compatibleTarget(other);
    }

    boolean sameStalledReading(ReferenceEvidence other) {
        return reading != null && reading.equals(other.reading) && compatibleTarget(other)
                && Objects.equals(room, other.room)
                && (!Collections.disjoint(names, other.names) || !Collections.disjoint(names, other.words)
                || !Collections.disjoint(words, other.names));
    }

    boolean commonVenue(ReferenceEvidence other, String here, String there) {
        if (room != null && other.room != null && !room.equals(other.room)) return false;
        if (!Collections.disjoint(venues, other.venues)) return true;
        // A shared controlled landmark must also occur as a complete site fragment on at least one side.
        for (String term : here.split(" ")) {
            if (term.length() >= 3 && (venues.contains(key(term)) || other.venues.contains(key(term)))
                    && (" " + there + " ").contains(" " + term + " ")) return true;
        }
        return false;
    }

    String compare(ReferenceEvidence other) {
        var hints = new StringBuilder();
        if (journey != null) hints.append(journey.compare(other.journey));
        if (code != null && other.code != null && code.comparable(other.code)) {
            hints.append(code.index == other.code.index ? "位置标识一致 " : "位置标识不同 ");
        } else if (number != null && other.number != null && number > 0 && other.number > 0) {
            hints.append(number.equals(other.number) ? "短号数值相同 " : "短号数值不同 ");
        }
        if (frame != null && other.frame != null && frame.landmark.equals(other.frame.landmark)
                && frame.facingAway != other.frame.facingAway) {
            hints.append(frame.sameSide(other.frame) ? "同参照换向同侧 " : "同参照换向异侧 ");
        }
        if (!Collections.disjoint(words, other.words)) hints.append("地点用词重合");
        return hints.toString().strip();
    }
}
