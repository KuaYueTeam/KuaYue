package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyFixtures.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;

/** Surveyed corridors for testing transfers through the same import path the workbench uses. */
public final class LkjJunctionPapers {
    private LkjJunctionPapers() {}

    public static List<SurveyDocument> interval() {
        var docs = papers(true);
        var interval = docs.getLast();
        var gates = new ArrayList<>(interval.map.gates);
        for (int at : List.of(56, 65)) gates.add(new Gate(interval.map.rails.getFirst().point(at), true,
                SignalKind.BLOCK, UUID.randomUUID(), Integer.toString(at)));
        interval.map = new SurveyRails(interval.map.rails, gates, interval.map.turns);
        return docs;
    }

    public static List<SurveyDocument> junction(boolean through, boolean stock) {
        var docs = LkjSurveyImportTest.papers(through ? 3 : 2);
        var middle = docs.get(1);
        var main = middle.map.rails.getFirst();
        var west = rail("down", 100, 185, "d1", "fork", 100, 185);
        var east = rail("down", 185, 200, "fork", "d2", 185, 200);
        var branch = rail("G", 0, 15, "fork", "g1", 185, 200);
        var gates = new ArrayList<>(middle.map.gates);
        gates.removeIf(g -> g.kind() == SignalKind.BLOCK);
        gates.add(new Gate(west.point(100), true, SignalKind.ENTRY, UUID.randomUUID(), "A"));
        gates.add(new Gate(east.point(200), false, SignalKind.ENTRY, UUID.randomUUID(), "C"));
        gates.add(new Gate(branch.point(15), false, SignalKind.ENTRY, UUID.randomUUID(), "G"));
        middle.map = new SurveyRails(List.of(west, east, middle.map.rails.getLast(), branch), gates, Set.of("down+>G+"));
        var route = middle.routes.getFirst();
        route.adopted.path = through ? List.of(new Leg("down", 100, 185), new Leg("down", 185, 200))
                : List.of(new Leg("down", 100, 125));
        if (!through) route.adopted.end = new Waypoint(main.point(125));
        if (stock) {
            var t = new Stock();
            t.id = UUID.randomUUID();
            t.name = "I";
            t.point = main.point(125);
            t.pins = List.of(main.point(110), main.point(175));
            t.path = List.of(new Leg("down", 110, 175));
            middle.stocks.add(t);
        }
        var line = UUID.randomUUID();
        middle.lines.add(new Line(line, "G线"));
        single(middle, line, main.point(125), branch.point(15), main.point(125),
                List.of(new Leg("down", 125, 185), new Leg("G", 0, 15)), 0);
        var far = document(line);
        far.station = UUID.randomUUID();
        far.name = "戊";
        var last = rail("G", 15, 115, "g1", "g2", 200, 300);
        far.map = new SurveyRails(List.of(last), List.of(
                new Gate(last.point(15), true, SignalKind.ENTRY, UUID.randomUUID(), "X"),
                new Gate(last.point(40), false, SignalKind.EXIT, UUID.randomUUID(), "X1"),
                new Gate(last.point(95), true, SignalKind.EXIT, UUID.randomUUID(), "S3")), Set.of());
        single(far, line, last.point(15), last.point(115), last.point(70),
                List.of(new Leg("G", 15, 115)), 75000);
        docs.add(far);
        return docs;
    }

    private static void single(SurveyDocument doc, UUID line, Point start, Point end, Point centre,
            List<Leg> path, long mm) {
        var route = new Route(new RouteService(line, RouteService.Direction.BOTH, 0));
        route.adopted = new RoutePlan();
        route.adopted.start = new Waypoint(start);
        route.adopted.end = new Waypoint(end);
        route.adopted.path = path;
        route.centres.add(new Located(centre));
        route.mileage.add(mark(start, mm));
        route.mileage.add(mark(end, mm + Math.round(length(path) * 1000)));
        doc.routes.add(route);
    }
}
