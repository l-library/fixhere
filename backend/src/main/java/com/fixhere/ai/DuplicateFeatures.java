package com.fixhere.ai;

import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.fixhere.ai.PlaceEvidence.Part.*;

/** Bounded facts extracted from redacted text. Never retain the underlying report or location. */
public final class DuplicateFeatures {
    private static final String DIGITS = "零一二三四五六七八九";
    private static final String HAN_NUMBER = "[一二三四五六七八九]?十[一二三四五六七八九]?|[一二三四五六七八九]";
    static final String NUMBER = "([0-9]{1,3}|" + HAN_NUMBER + ")";
    static final String DIRECTION = "[前后左右东南西北]";
    static final String TOWARD = "[往向到至]" + DIRECTION + "[面边侧方]?";
    static final Pattern ORDINAL = Pattern.compile(
            "(?<![往向到至])[从自由]?([左右东南西北])[面边侧方]?(?:" + TOWARD
            + ")?(?:开始)?[数起]第?" + NUMBER + "(个|只|盏|张|扇|台|座)");
    private static final String POLE_NAME = "(?:路灯杆?|灯杆)";
    // Consume four-digit tags to keep them out of room keywords. Only 1–3 digits are comparable.
    private static final String POLE_NUMBER = "(?:[零〇](?=[一二三四五六七八九]号))?([0-9]{1,4}|" + HAN_NUMBER + ")";
    private static final String POLE_TAG = "编号(?:\\h*[为是:])?\\h*";
    // Look ahead for the name so “5号路灯杆6号” exposes both numbers to the uniqueness check.
    private static final Pattern POLE = Pattern.compile(
            "(?<![A-Za-z0-9零〇一二三四五六七八九十百千万年月./-])(?:第\\h*)?" + POLE_NUMBER + "\\h*号\\h*(?=的?" + POLE_NAME + ")"
            + "|" + POLE_NAME + "\\h*(?:第\\h*|" + POLE_TAG + ")?" + POLE_NUMBER + "\\h*号(?![楼栋室座房])"
            + "|" + POLE_NAME + "\\h*" + POLE_TAG + POLE_NUMBER + "(?=$|[,，。；;！!()（）\\r\\n])");
    private static final Pattern UNCLEAR_POLE = Pattern.compile(
            "或|不确定|记不清|好像|大概|可能|疑似|不是|并非|附近|[吗?？]"
            + "|[0-9零〇一二三四五六七八九十]号?" + POLE_NAME + "?[、,，和与及至到/—-]第?[0-9零〇一二三四五六七八九十]");
    private static final Pattern TAP_DRY = Pattern.compile(
            "龙头(?:并)?(?:没有|没|不|未)(?:再)?(?:漏|滴水|渗水)|(?:不是|并非)水?龙头(?:漏水|滴水|渗水)");
    private static final Pattern TAP_LEAK = Pattern.compile(
            "龙头(?:已经|关了|拧紧后?|关紧后?|关闭后?)?(?:还在|还|在|一直|仍然|也)?(?:漏水|滴水|渗水)");
    private static final Pattern PIPE_LEAK = Pattern.compile(
            "(?:水管|管道|软管|弯管)(?:接口|接头)?(?:在|一直)?(?:漏水|滴水|渗水)|(?:漏水|滴水|渗水)的是(?:下方|下面|底下)?的?(?:水管|管道|软管|弯管)");
    private static final Pattern STATION = Pattern.compile(
            NUMBER + "[楼层]([东南西北]门)([内外]?)(?:饮水台|饮水处|饮水点)(?:[左右](?:侧|边|手边))?");
    private static final Pattern SIDE = Pattern.compile("([左右])(?:侧|边|手边)");
    private static final Pattern STUCK = Pattern.compile("(?:龙头|开关)(?:已经|完全)?(?:卡死|卡住|拧不动|转不动|打不开)");
    private static final Pattern NO_FLOW = Pattern.compile("出不了水|接不到水|不出水|无法出水|没有水流出");
    private static final Pattern OTHER_FAULT = Pattern.compile(
            "电源|灯|照明|空调|风扇|热水|冷水|冷热|不是|并非|不再|正常|恢复|修好|排除|没发现|未发现");

    private record Ordinal(String direction, int number, String unit) {}
    private record Outlet(int floor, String gate, String position, String side) {
        boolean conflictsWith(Outlet other) {
            return floor != other.floor || !gate.equals(other.gate) || !side.equals(other.side)
                    || (!position.isEmpty() && !other.position.isEmpty() && !position.equals(other.position));
        }
    }
    private enum Leak { TAP, PIPE_NOT_TAP, UNKNOWN }

    private final Ordinal ordinal;
    private final Seating seating;
    private final Integer pole;
    private final Leak leak;
    private final Outlet outlet;
    private final FaultEvidence fault;
    private final PlaceEvidence place;
    private final ReferenceEvidence reference;
    private final FailureSequence sequence;
    private final AssetPosition asset;
    private final RoutePosition route;
    private final IncidentEvidence incident;
    private final LocatedFault located;
    private final String componentHint;
    private final boolean ambiguousIndex;

    public DuplicateFeatures(String description, String location) {
        // Never associate a trailing counting phrase in one field with a row in the other.
        String text = location + "\n" + description;
        String compact = text.replaceAll("[ \\t]+", "");
        ordinal = unique(ORDINAL, compact, m -> new Ordinal(m.group(1), number(m.group(2)), m.group(3)));
        seating = new Seating(location, description);
        pole = unclearPole(location) || unclearPole(description) ? null
                : unique(POLE, compact, DuplicateFeatures::poleNumber);
        boolean ambiguousPole = pole == null && POLE.matcher(compact).find();
        ambiguousIndex = ambiguousPole || ordinal == null && ORDINAL.matcher(compact).find();
        String current = FaultEvidence.activeClauses(description);
        fault = new FaultEvidence(description, location, current, ambiguousPole);
        place = new PlaceEvidence(location, description);
        reference = new ReferenceEvidence(location, description);
        sequence = FailureSequence.extract(description);
        asset = new AssetPosition(location);
        route = RoutePosition.extract(location, description);
        incident = new IncidentEvidence(description, location, current);
        located = LocatedFault.extract(location, current, incident, asset);
        leak = leakSource(description, current);
        var station = STATION.matcher(location);
        String side = unique(SIDE, text, m -> m.group(1));
        outlet = side != null && station.matches() && STUCK.matcher(current).find()
                && NO_FLOW.matcher(current).find() && !OTHER_FAULT.matcher(description).find()
                ? new Outlet(number(station.group(1)), station.group(2), station.group(3), side) : null;
        componentHint = specificHint();
    }

    private static boolean unclearPole(String field) {
        if (!field.contains("灯")) return false;
        String compact = field.replaceAll("\\h+", "");
        return UNCLEAR_POLE.matcher(compact).find() && POLE.matcher(compact).find();
    }

    private static Integer poleNumber(Matcher match) {
        for (int i = 1; i <= match.groupCount(); i++) {
            String value = match.group(i);
            if (value == null) continue;
            int id = number(value);
            return value.length() <= 3 && id > 0 ? id : null;
        }
        return null;
    }

    /** Only for extracting other place keywords. A pole tag must not also become a room number. */
    public static String withoutPoleTags(String redacted) {
        return POLE.matcher(redacted).replaceAll(" ");
    }

    private static Leak leakSource(String fault, String current) {
        if (fault.contains("排除") || fault.contains("没发现") || fault.contains("未发现")
                || fault.contains("没有发现") || fault.contains("怀疑")) return Leak.UNKNOWN;
        var denied = TAP_DRY.matcher(fault);
        if (denied.find()) {
            return PIPE_LEAK.matcher(current).find() && !TAP_LEAK.matcher(current).find()
                    ? Leak.PIPE_NOT_TAP : Leak.UNKNOWN;
        }
        if (fault.contains("不是") || fault.contains("并非")) return Leak.UNKNOWN;
        return TAP_LEAK.matcher(current).find() ? Leak.TAP : Leak.UNKNOWN;
    }

    // A description mentioning several different fixtures is insufficient for a hard decision.
    static <T> T unique(Pattern pattern, String text, Function<Matcher, T> extract) {
        var matcher = pattern.matcher(text);
        T value = null;
        while (matcher.find()) {
            T next = extract.apply(matcher);
            if (next == null || value != null && !value.equals(next)) return null;
            value = next;
        }
        return value;
    }

    static int number(String value) {
        if (Character.isDigit(value.charAt(0))) return Integer.parseInt(value);
        int ten = value.indexOf('十');
        if (ten < 0) return DIGITS.indexOf(value);
        int tens = ten == 0 ? 1 : DIGITS.indexOf(value.charAt(0));
        return 10 * tens + (ten + 1 == value.length() ? 0 : DIGITS.indexOf(value.charAt(ten + 1)));
    }

    boolean conflictsWith(DuplicateFeatures other) {
        boolean floor = place.shares(other.place, FLOOR);
        boolean scope = place.shares(other.place, ROOM) || floor && place.shares(other.place, ZONE);
        if (reference.conflictsWith(other.reference, floor, scope)) return true;
        if (route != null && other.route != null && route.conflictsWith(other.route)) return true;
        if (ordinal != null && other.ordinal != null && ordinal.direction.equals(other.ordinal.direction)
                && ordinal.unit.equals(other.ordinal.unit) && ordinal.number != other.ordinal.number) return true;
        if (seating.conflictsWith(other.seating)) return true;
        if (pole != null && other.pole != null && !pole.equals(other.pole)) return true;
        if (leak != Leak.UNKNOWN && other.leak != Leak.UNKNOWN && leak != other.leak) return true;
        if (place.conflictsWith(other.place) || fault.conflictsWith(other.fault)
                || asset.conflictsWith(other.asset) || incident.conflictsWith(other.incident)) return true;
        return outlet != null && other.outlet != null && outlet.conflictsWith(other.outlet);
    }

    String comparison(DuplicateFeatures other) {
        var hints = reference.compare(other.reference);
        if (seating.sameFromOppositeOrigins(other.seating)) hints += " 反向换算同排同侧";
        if (reference.sameEntrance(other.reference) && incident.complementaryMotion(other.incident)
                && !conflictsWith(other)) hints += " 出入口方位相同 双方均涉及闭合速度控制";
        return hints.strip();
    }

    boolean resolvesReversedCount(DuplicateFeatures other) {
        return seating.sameFromOppositeOrigins(other.seating) && fault.needsSeatPosition()
                && sameSpecificFaultAtSite(other);
    }

    boolean sameLocatedSequence(DuplicateFeatures other) {
        if (sequence == null || !sequence.agrees(other.sequence) || ambiguousIndex || other.ambiguousIndex
                || incident.repaired() || other.incident.repaired() || conflictsWith(other)
                || !reference.compatibleView(other.reference) || !asset.compatibleScope(other.asset)
                || !seating.sameIndex(other.seating) || !Objects.equals(ordinal, other.ordinal)
                || !Objects.equals(pole, other.pole)) return false;
        String point = incident.positionHint();
        boolean named = place.shares(other.place, GATE) && !point.isEmpty() && point.equals(other.incident.positionHint());
        return reference.sameLocator(other.reference, place.shares(other.place, FLOOR), named);
    }

    boolean corroboratesUnknown(DuplicateFeatures other) {
        if (sameLocatedSequence(other)) return true;
        if (!incident.reliable() || !other.incident.reliable() || conflictsWith(other)
                || ambiguousIndex || other.ambiguousIndex || !reference.compatibleView(other.reference)
                || !Objects.equals(ordinal, other.ordinal) || !Objects.equals(pole, other.pole)
                || asset.differentBuildings(other.asset)) return false;
        if (incident.has(IncidentEvidence.Signal.FROZEN) && other.incident.has(IncidentEvidence.Signal.FROZEN)
                && seating.sameIndex(other.seating) && incident.sameDistinctiveFailure(other.incident)
                && reference.sameStalledReading(other.reference)) {
            return place.shares(other.place, ROOM)
                    || place.shares(other.place, FLOOR) && place.shares(other.place, BEARING);
        }
        return reference.sameEntrance(other.reference) && seating.compatibleEntrance(other.seating)
                && (incident.corroboratesImpact(other.incident) || other.incident.corroboratesImpact(incident))
                && reference.commonVenue(other.reference, incident.positionHint(), other.incident.positionHint());
    }

    boolean sameSpecificFaultAtSite(DuplicateFeatures other) {
        return sameSpecificFaultAtSite(other, false);
    }

    boolean competingPrinter(DuplicateFeatures other) {
        return asset.competingPrinter(other.asset);
    }

    boolean sameSpecificFaultAtSite(DuplicateFeatures other, boolean competingPrinter) {
        if (ambiguousIndex || other.ambiguousIndex || incident.repaired() || other.incident.repaired()
                || !Objects.equals(ordinal, other.ordinal) || !Objects.equals(pole, other.pole)
                || conflictsWith(other)) return false;
        if (located != null && located.agrees(other.located, asset, other.asset)
                && (located.kind() != LocatedFault.Kind.PRINT || !competingPrinter)
                && (located.kind() != LocatedFault.Kind.POWER || seating.sameIndex(other.seating))) return true;
        if (componentHint.isEmpty() && other.componentHint.isEmpty()
                && incident.sameDistinctiveFailure(other.incident) && seating.sameIndex(other.seating)) {
            if (asset.sameMachine(other.asset)) return true;
            if (place.sameRoomSide(other.place) && reference.compatibleView(other.reference)
                    && incident.sameFixture(other.incident)) return true;
        }
        if (!fault.sameSpecificFault(other.fault)) return false;
        if (fault.needsSeatPosition()) return seating.sameSeat(other.seating);
        return place.sameSite(other.place) && seating.sameIndex(other.seating)
                && (!fault.needsOrdinal() || ordinal != null);
    }

    boolean sameStuckOutlet(DuplicateFeatures other) {
        return outlet != null && outlet.equals(other.outlet) && !incident.repaired() && !other.incident.repaired()
                && !conflictsWith(other);
    }

    private String specificHint() {
        if (outlet != null) return "饮水台开关卡住 无法出水";
        String leakHint = switch (leak) {
            case TAP -> "龙头漏水";
            case PIPE_NOT_TAP -> "龙头未漏水 管道漏水";
            case UNKNOWN -> "";
        };
        return (fault.hint() + " " + leakHint).strip();
    }

    public String faultHint() {
        return incident.hint(incident.repaired() ? "" : componentHint);
    }

    public String contextHint() {
        return incident.contextHint(componentHint.isEmpty());
    }

    // Preserve the established component vocabulary. Avoid treating incidental landmarks as faults
    // when a cross-device symptom was recognized, or reviving an already repaired problem.
    public boolean includeKeywords() {
        return !incident.repaired() && (!componentHint.isEmpty() || !incident.hasSignal());
    }

    /** Intermediate text for the legacy component whitelist. Landmarks remain in placeHint(). */
    public static String componentKeywords(String redactedDescription, String redactedLocation) {
        return FaultEvidence.activeClauses(redactedDescription + "\n" + CandidateSemantics.withoutLandmarks(redactedLocation));
    }

    public String placeHint() {
        var words = new StringBuilder();
        if (route != null) words.append(route.hint()).append(' ');
        if (ordinal != null) words.append("从").append(ordinal.direction).append("数第")
                .append(ordinal.number).append(ordinal.unit).append(' ');
        String row = seating.hint();
        if (!row.isEmpty()) words.append(row).append(' ');
        if (pole != null) words.append("灯杆").append(pole).append("号 ");
        if (outlet != null) words.append(outlet.side).append("侧 ");
        words.append(place.hint()).append(' ').append(asset.hint()).append(' ').append(incident.positionHint());
        return words.toString().strip();
    }
}
