package com.fixhere.ai;

import java.util.regex.Pattern;

import static com.fixhere.ai.DuplicateFeatures.unique;
import static com.fixhere.ai.IncidentEvidence.Signal.*;

/**
 * Corroboration for a valid but incomplete match list. Each key needs an active symptom
 * and a specific physical reference. Only normalized values are retained, never the text.
 */
record LocatedFault(Kind kind, String position) {
    enum Kind { FLUSH, PRINT, POWER, CLOSING, TILT_RACK, COVER }

    private static final Pattern AMBIGUOUS = Pattern.compile(
            "不清楚|或者|大概|已恢复|刚修|修过|没再|未再|没有再|已解决|已经正常|没有异常|无异常|[?？]|"
            + "消失|消除|不存在|没问题|完好|没有?关得|没有?出现|未出现|并不|并未|没坏|没故障");
    private static final Pattern MASKED_CLAUSE = Pattern.compile("(?m)^.*\\[已隐去].*$");
    private static final Pattern WC = Pattern.compile("([东西南北])(?:侧|边|头|楼梯旁|楼梯边)?([男女])(?:卫生间|洗手间|厕所)");
    private static final Pattern MANUAL = Pattern.compile("(?:按|手动).{0,10}(?<![不未没])(?:能冲|才出水|可以冲)");
    private static final Pattern PAPER_SIDE = Pattern.compile(
            "(?:纸|印出来|印件|印出的).{0,10}?(?:靠|偏|最)?([左右])(?:边|面|侧)?.{0,6}(?:黑线|黑道|竖杠|条纹|黑条|竖线)");
    private static final Pattern WINDOW_ROW = Pattern.compile("([东西南北])窗第?" + DuplicateFeatures.NUMBER + "排");
    private static final Pattern SHARED = Pattern.compile("共用|共享|两个口一起|同时断电|一起没电|一起断电");
    private static final Pattern ROOM = Pattern.compile(
            "(?:^|教室|会议室|实验室)([1-9][0-9]{2,3})(?=室|教室|后门|前门|[前后]排|靠|[,。])");
    private static final Pattern DOOR = Pattern.compile("([前后])(?:门|出口)");
    private static final Pattern WINDOW = Pattern.compile("靠(?:外|内)?窗|临窗|窗边");
    private static final Pattern TERRACE = Pattern.compile("([东西南北])(?:侧|头|边)?(?:公共)?(?:晒台|晾衣台|晾晒台)");
    private static final Pattern FACING = Pattern.compile("正对(?:着)?(?:进?门|入口)|进门正对");
    private static final Pattern RACK = Pattern.compile("[晾晒]衣[架杆]|双杆架");
    // A second rod described as working normally is not another location for the failure.
    private static final Pattern ROD = Pattern.compile(
            "(?:靠|朝楼)?([里内外])(?:面|侧|边)?的?[那一]根(?=.{0,18}(?:歪|斜|垂|下沉|一边高|一头高))");
    private static final Pattern TRACK = Pattern.compile("(起点|终点)(?:线)?");
    private static final Pattern BEND = Pattern.compile("弯道|第一个弯|转弯处");
    private static final Pattern HYDRANT = Pattern.compile("消防栓|消火栓");
    private static final Pattern PLATE = Pattern.compile("沟盖|盖板|格栅|井盖|铁板|钢板");
    private static final Pattern OTHER_SURFACE = Pattern.compile("横杆|栏杆|护栏|扶手|木板|围栏|盖.{0,4}正常");

    static LocatedFault extract(String location, String active, IncidentEvidence incident, AssetPosition asset) {
        if (!incident.reliable() || location.contains("[已隐去]")) return null;
        active = MASKED_CLAUSE.matcher(active).replaceAll("");
        String place = location.replaceAll("\\h+", "");
        String text = place + "\n" + active;
        if (AMBIGUOUS.matcher(text).find()) return null;
        if (incident.has(SENSOR) && !incident.has(CONTINUOUS) && MANUAL.matcher(active).find()) {
            String section = unique(WC, place, m -> m.group(1) + m.group(2));
            if (section != null) return new LocatedFault(Kind.FLUSH, section);
        }
        if (incident.has(LINE) && asset.consistentPrintNumber(active)) {
            String side = unique(PAPER_SIDE, active, m -> m.group(1));
            if (side != null) return new LocatedFault(Kind.PRINT, side);
        }
        if (incident.has(POWER_LOSS) && SHARED.matcher(active).find()) {
            String row = unique(WINDOW_ROW, place, m -> m.group(1) + DuplicateFeatures.number(m.group(2)));
            String seats = asset.sharedPowerSeats(active);
            if (row != null && !seats.isEmpty()) return new LocatedFault(Kind.POWER, row + "/" + seats);
        }
        if (incident.describes("闭合冲击") && WINDOW.matcher(place).find()) {
            String room = unique(ROOM, place, m -> m.group(1));
            String door = unique(DOOR, text, m -> m.group(1));
            if (room != null && door != null) return new LocatedFault(Kind.CLOSING, room + door);
        }
        if (incident.has(TILT) && FACING.matcher(place).find() && RACK.matcher(text).find()) {
            String terrace = unique(TERRACE, place, m -> m.group(1));
            String rod = unique(ROD, active, m -> m.group(1).replace('里', '内'));
            if (terrace != null && rod != null) return new LocatedFault(Kind.TILT_RACK, terrace + rod);
        }
        if (incident.describes("受力翘动") && PLATE.matcher(text).find() && HYDRANT.matcher(text).find()
                && BEND.matcher(text).find() && !OTHER_SURFACE.matcher(active).find() && !incident.describes("部件缺失")) {
            String line = unique(TRACK, text, m -> m.group(1));
            if (line != null) return new LocatedFault(Kind.COVER, line);
        }
        return null;
    }

    boolean agrees(LocatedFault other, AssetPosition asset, AssetPosition candidate) {
        if (!equals(other) || !asset.compatibleScope(candidate)) return false;
        return switch (kind) {
            case FLUSH -> asset.sameStall(candidate);
            case PRINT -> asset.complementsPrinter(candidate);
            default -> true;
        };
    }
}
