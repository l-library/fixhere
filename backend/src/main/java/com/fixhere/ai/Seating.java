package com.fixhere.ai;

import static com.fixhere.ai.DuplicateFeatures.*;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A row ordinal is comparable across origins only within one known block of seats. */
final class Seating {
    private static final Pattern ROW = Pattern.compile("最后一排|末排|首排|(?:第|(?<=[数起]))" + NUMBER + "排");
    private static final int ROW_CONTEXT = 40;
    private static final Pattern ROW_ORIGIN = Pattern.compile(
            "(?:[从自由]?(" + DIRECTION + ")[面边侧方]?(?:" + TOWARD + "(?:开始)?[数起]?|(?:开始)?[数起])|倒数)\\z");
    private static final Pattern ROW_NOTE = Pattern.compile("[（(]([^()（）\\r\\n]{1," + ROW_CONTEXT + "})[）)]");
    // A leftover counting cue means we missed the origin, e.g. the “南” in “从门口往南数” is a destination.
    private static final Pattern UNPARSED_ORIGIN = Pattern.compile(
            "(?:[数起往向到至]|(?:开始|起点|数起)的?|(?:从|由|自(?!习))[^，,。;；!?！？排\\r\\n]*)\\z");
    // “六排座位” describes a block here, but “第六排座位” identifies a single row.
    private static final String SEATS = "排(?:座位|座椅|椅子)";
    private static final Pattern TOTAL = Pattern.compile(
            "(?:一共|总共|合计|共计|共有|共|总计|总排数[为是:]?)" + NUMBER + "(?:" + SEATS + "|排)"
            + "|(?<![第起数前后约近0-9零一二三四五六七八九十])" + NUMBER + SEATS);
    private static final Pattern EDGE = Pattern.compile(
            "(?:靠近?|临近?|紧邻|挨着)(?:过道|走道)|(?:过道|走道)(?:旁边?|边上?)|靠窗|窗边|最?[左右](?:手?边|侧|端)|外侧|内侧");
    private static final Pattern UNSURE = Pattern.compile(
            "或|大概|大约|约有|排左右|排上下|可能|好像|不确定|记不清|左右两|另一个|另一[个张把处]|旁边的|附近|[?？]");
    private static final Pattern SEAT_NO = Pattern.compile("座位?号|[零一二两三四五六七八九十0-9]{1,4}(?:号|座|列|个|张|把)");
    private record Span(Row row, int start, int end) {}

    private record Row(String origin, int number) {
        private static String originOf(Matcher origin) {
            return origin.group(1) == null ? "后" : origin.group(1);
        }

        static Span parse(String text, Matcher match) {
            int start = match.start();
            // A single pause can separate the counting phrase from the row, as in “从北数，第二排”.
            if (start > 0 && "，,：:".indexOf(text.charAt(start - 1)) >= 0) start--;
            int context = Math.max(0, start - ROW_CONTEXT);
            var prefix = ROW_ORIGIN.matcher(text).region(context, start);
            String direction = "";
            if (prefix.find()) {
                direction = originOf(prefix);
                start = prefix.start();
            }
            if (UNPARSED_ORIGIN.matcher(text).region(context, start).find()) return null;
            int end = match.end();
            var note = ROW_NOTE.matcher(text).region(match.end(), text.length());
            if (note.lookingAt()) {
                var suffix = ROW_ORIGIN.matcher(note.group(1));
                if (suffix.matches()) {
                    String after = originOf(suffix);
                    if (!direction.isEmpty() && !direction.equals(after)) return null;
                    direction = after;
                    end = note.end();
                } else if (UNPARSED_ORIGIN.matcher(note.group(1)).find()) {
                    return null;
                }
            }
            int index = switch (match.group()) {
                case "首排" -> 1;
                case "末排", "最后一排" -> -1;
                default -> DuplicateFeatures.number(match.group(1));
            };
            return new Span(new Row(direction, index), start, end);
        }

        int fromStart(int total) {
            int n = number == -1 ? total : number;
            return switch (origin) {
                case "后", "右", "南", "西" -> total + 1 - n;
                default -> n;
            };
        }

        String axis() {
            return switch (origin) {
                case "左", "右" -> "左右";
                case "东", "西" -> "东西";
                case "南", "北" -> "南北";
                default -> "前后";
            };
        }

        String hint() {
            if (number == -1) return "末排";
            return (origin.isEmpty() ? "" : "从" + origin + "数") + "第" + number + "排";
        }
    }

    private final Row row;
    private final Integer total;
    private final String edge;
    private final UUID section;
    private final boolean ambiguous;
    private final boolean rowInLocation;

    Seating(String location, String description) {
        String place = location.replaceAll("\\h+", "");
        rowInLocation = ROW.matcher(place).find();
        String extra = description.replaceAll("\\h+", "");
        String text = place + "\n" + extra;
        row = unique(ROW, text, m -> {
            var span = Row.parse(text, m);
            return span == null ? null : span.row;
        });
        // A count in another clause of the narrative may refer to a different block.
        Integer count = unique(TOTAL, place, m -> number(m.group(1) == null ? m.group(2) : m.group(1)));
        boolean unclear = UNSURE.matcher(text).find() || TOTAL.matcher(extra).find()
                || count == null && TOTAL.matcher(place).find()
                || count != null && count < 1 || row != null && row.number == 0;
        total = unclear ? null : count;
        ambiguous = row == null && ROW.matcher(text).find();
        edge = unique(EDGE, place, m -> edgeOf(m.group()));
        var match = ROW.matcher(place);
        var span = row != null && match.find() ? Row.parse(place, match) : null;
        // Keep unknown landmarks distinct. Neither this equality key nor an arbitrary landmark is sent.
        if (span == null || unclear || place.contains("[已隐去]") || SEAT_NO.matcher(text).find()
                || EDGE.matcher(extra).find() || edge == null && EDGE.matcher(place).find()) {
            section = null;
        } else {
            String name = place.substring(0, span.start) + place.substring(span.end);
            name = EDGE.matcher(TOTAL.matcher(name).replaceAll("")).replaceAll("").replaceAll("[，,：:。()（）]", "");
            section = name.length() < 2 ? null : UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String edgeOf(String value) {
        if (value.contains("道")) return "靠过道";
        if (value.contains("窗")) return "靠窗";
        if (value.contains("左")) return "左侧";
        if (value.contains("右")) return "右侧";
        return value;
    }

    private boolean sameSection(Seating other) {
        return section != null && section.equals(other.section) && row.axis().equals(other.row.axis())
                && (total == null || other.total == null || total.equals(other.total));
    }

    // A plain ordinal is counted from the front, never from a compass direction.
    private int blockSize(Seating other) {
        if (!sameSection(other)) return 0;
        Integer size = total == null ? other.total : total;
        return size != null && row.number <= size && other.row.number <= size ? size : 0;
    }

    boolean conflictsWith(Seating other) {
        if (row == null || other.row == null) return false;
        int size = blockSize(other);
        if (size > 0) return row.fromStart(size) != other.row.fromStart(size);
        if (!row.origin.equals(other.row.origin) || row.number == other.row.number) return false;
        // Without a size the last numbered row is unknown. Keep only the first/last distinction.
        if (row.number == -1 || other.row.number == -1) return row.number == 1 || other.row.number == 1;
        return true;
    }

    boolean sameSeat(Seating other) {
        if (edge == null || !edge.equals(other.edge) || !sameSection(other)) return false;
        int size = blockSize(other);
        if (size > 0) return row.fromStart(size) == other.row.fromStart(size);
        return total == null && other.total == null && row.equals(other.row);
    }

    boolean sameIndex(Seating other) {
        return !ambiguous && !other.ambiguous && Objects.equals(row, other.row);
    }

    boolean compatibleEntrance(Seating other) {
        // A row mentioned only in the narrative can be the observer's seat, not the entrance.
        return !rowInLocation && !other.rowInLocation || sameIndex(other);
    }

    // Unlike an implicit front row, both origins are stated. sameSeat checks the same block,
    // axis, edge, total and the converted row. Do not infer a common size from two ordinals.
    boolean sameFromOppositeOrigins(Seating other) {
        return sameSeat(other) && !row.origin.isEmpty() && !other.row.origin.isEmpty()
                && !row.origin.equals(other.row.origin) && row.number > 0 && other.row.number > 0;
    }

    String hint() {
        if (row == null) return "";
        return (total == null || row.number > total ? "" : "共" + total + "排 ")
                + row.hint() + (edge == null ? "" : " " + edge);
    }
}
