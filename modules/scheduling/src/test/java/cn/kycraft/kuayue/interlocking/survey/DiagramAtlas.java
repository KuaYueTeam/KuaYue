package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Game probe and import test build the real scanner format. Deliberately unequal directions. */
public class DiagramAtlas {
    public static byte[] transfer() throws java.io.IOException {
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var pages = new ArrayList<SurveyDocument>();
        for (int i = 0; i < 3; i++) {
            var d = new SurveyDocument();
            d.id = UUID.randomUUID();
            d.station = UUID.randomUUID();
            d.name = List.of("甲", "乙", "丙").get(i);
            d.dimension = "minecraft:overworld";
            int left = i * 100, centre = left + 50, right = left + 100;
            var rail = new Rail("track", "v" + i, "v" + (i + 1), left, right,
                    List.of(new Vec3(left, 0, 0), new Vec3(right, 0, 0)));
            d.map = new SurveyRails(List.of(rail), List.of(
                    new Gate(rail.point(left), true, SignalKind.ENTRY),
                    new Gate(rail.point(right), false, SignalKind.ENTRY)), Set.of());
            d.centres.add(new Located(rail.point(centre)));
            var stock = new Stock();
            stock.name = "Ⅰ";
            stock.point = rail.point(centre);
            stock.path = List.of(new Leg("track", centre - 20, centre + 20));
            d.stocks.add(stock);
            for (var line : i == 1 ? List.of(a, b) : List.of(i == 0 ? a : b)) {
                boolean first = line.equals(a);
                d.lines.add(new Line(line, first ? "甲乙" : "乙丙"));
                int from = i == 1 && !first ? centre : left;
                int to = i == 1 && first ? centre : right;
                var route = new Route(new RouteService(line, true, 0));
                route.adopted = new RoutePlan();
                route.adopted.start = new Waypoint(rail.point(from));
                route.adopted.end = new Waypoint(rail.point(to));
                route.adopted.path = List.of(new Leg("track", from, to));
                for (int x : List.of(from, to)) {
                    var mark = new MileageMark();
                    mark.point = rail.point(x);
                    mark.millimetres = (first ? 973L + x : x - 150L) * 1000;
                    if (i == 1 && first && x == centre) mark.after = 2_345_000L;
                    route.mileage.add(mark);
                }
                d.routes.add(route);
            }
            pages.add(d);
        }
        return SurveyDocumentCodec.encodeScan(pages, new SurveyDocument());
    }

    public static byte[] scan() throws java.io.IOException {
        return scan(false, false);
    }

    /** The up rail at the second station has its own measured centre or no mark at all. */
    public static byte[] upCentre(Double shift) throws java.io.IOException {
        var pages = SurveyScan.read(scan());
        var station = pages.get(1);
        var centre = station.centres.stream().filter(c -> c.point.edge().equals("u")).findFirst().orElseThrow();
        if (shift == null) station.centres.remove(centre);
        else centre.point = station.map.pointAt("u", centre.point.at() + shift);
        return SurveyDocumentCodec.encodeScan(pages, new SurveyDocument());
    }

    public static byte[] scan(boolean gap, boolean includeInterval) throws java.io.IOException {
        return scan(gap, includeInterval, Layout.DOUBLE);
    }

    public static byte[] singleTrack() throws java.io.IOException {
        return scan(false, false, Layout.SINGLE);
    }

    /** A single survey entry with both directions and two mileage anchors on each sheet. */
    public static byte[] bidirectionalSurvey() throws java.io.IOException {
        return scan(false, false, Layout.BOTH);
    }

    public static byte[] twoLineCards() throws java.io.IOException {
        return scan(false, false, Layout.TWO_CARDS);
    }

    private enum Layout {
        DOUBLE,
        SINGLE,
        BOTH,
        TWO_CARDS
    }

    private static byte[] scan(boolean gap, boolean includeInterval, Layout layout)
            throws java.io.IOException {
        var freight = UUID.randomUUID();
        var pages = new ArrayList<SurveyDocument>();
        var id = UUID.randomUUID();
        String[] names = {"清河", "柳庄", "石桥", "南溪", "东平"};
        int[] marks = {0, 6000, 14000, 18000, 27000, 32000};
        for (int i = 0; i < names.length; i++) {
            var d = new SurveyDocument();
            d.id = UUID.randomUUID();
            d.station = UUID.randomUUID();
            d.name = names[i];
            d.dimension = "minecraft:overworld";
            d.lines.add(new Line(id, "清平线"));
            if (layout == Layout.TWO_CARDS) d.lines.add(new Line(freight, "清平货线"));
            var rails = new ArrayList<Rail>();
            var gates = new ArrayList<Gate>();
            for (boolean second : List.of(false, true)) {
                if (second && (layout == Layout.BOTH || layout == Layout.SINGLE)) continue;
                boolean up = second && layout != Layout.TWO_CARDS;
                boolean otherRail = second && layout != Layout.SINGLE;
                double k = otherRail ? 1.05 : 1;
                double lo = marks[i] * k, hi = marks[i + 1] * k;
                // Leave a separate 1 km sheet between the first two stations.
                if (gap && i == 0) hi -= 500 * k;
                if (gap && i == 1) lo += 500 * k;
                String edge = otherRail ? "u" : "d";
                var rail =
                        new Rail(
                                edge,
                                edge + i,
                                edge + (i + 1),
                                lo,
                                hi,
                                List.of(
                                        new Vec3(lo / k, 0, otherRail ? 10 : 0),
                                        new Vec3(hi / k, 0, otherRail ? 10 : 0)));
                if (!second || otherRail) {
                    rails.add(rail);
                    gates.add(new Gate(rail.point(lo), true, SignalKind.ENTRY));
                    gates.add(new Gate(rail.point(hi), false, SignalKind.ENTRY));
                }
                var line = second && layout == Layout.TWO_CARDS ? freight : id;
                var r = new Route(new RouteService(line, layout == Layout.BOTH || layout == Layout.SINGLE, 0));
                {
                    for (double position : List.of(lo, hi)) {
                        var mark = new MileageMark();
                        mark.point = rail.point(position);
                        mark.millimetres = Math.round(position * 1000);
                        r.mileage.add(mark);
                    }
                }
                double from = up ? hi : lo,
                        to = up ? lo : hi,
                        mid = (marks[i] + marks[i + 1]) * k / 2;
                r.adopted = new RoutePlan();
                r.adopted.path = List.of(new Leg(edge, from, to));
                r.adopted.start = new Waypoint(rail.point(from));
                r.adopted.end = new Waypoint(rail.point(to));
                if (!second || otherRail) d.centres.add(new Located(rail.point(mid)));
                var stock = second && !otherRail ? d.stocks.getFirst() : new Stock();
                stock.name = otherRail ? "Ⅱ" : "Ⅰ";
                stock.path = List.of(new Leg(edge, mid - 200, mid + 200));
                stock.point = rail.point(mid);
                if (!second || otherRail) d.stocks.add(stock);
                var via = new Waypoint(stock.point);
                via.stock = stock.id;
                r.adopted.via.add(via);
                d.routes.add(r);
            }
            d.map = new SurveyRails(rails, gates, Set.of());
            pages.add(d);
        }
        if (includeInterval) {
            var interval = new SurveyDocument();
            interval.id = UUID.randomUUID();
            interval.name = "清河—柳庄";
            interval.dimension = "minecraft:overworld";
            var rails = new ArrayList<Rail>();
            var gates = new ArrayList<Gate>();
            for (boolean up : List.of(false, true)) {
                String edge = up ? "u" : "d";
                double k = up ? 1.05 : 1;
                double lo = 5500 * k, hi = 6500 * k;
                var rail =
                        new Rail(
                                edge,
                                edge + "west",
                                edge + "east",
                                lo,
                                hi,
                                List.of(
                                        new Vec3(lo / k, 0, up ? 10 : 0),
                                        new Vec3(hi / k, 0, up ? 10 : 0)));
                rails.add(rail);
                gates.add(new Gate(rail.point(lo), false, SignalKind.ENTRY));
                gates.add(new Gate(rail.point(hi), true, SignalKind.ENTRY));
            }
            interval.map = new SurveyRails(rails, gates, Set.of());
            pages.add(interval);
        }
        return SurveyDocumentCodec.encodeScan(pages, new SurveyDocument());
    }
}
