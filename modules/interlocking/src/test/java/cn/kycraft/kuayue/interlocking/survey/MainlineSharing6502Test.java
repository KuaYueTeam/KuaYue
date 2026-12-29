package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.CarrierBand6502Test.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable;
import cn.kycraft.kuayue.interlocking.design.Station6502;
import cn.kycraft.kuayue.interlocking.design.StationDesign;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import org.junit.jupiter.api.Test;

import java.util.*;

/** Several line cards may register the same physical mainline at a shared station end. */
class MainlineSharing6502Test {
    static void addLine(List<SurveyDocument> docs, int document, RouteService.Direction dir, boolean reversed) {
        var doc = docs.get(document);
        var first = doc.routes.getFirst();
        var line = new Line(UUID.randomUUID(), "乙线");
        doc.lines.add(line);
        var copy = new Route(new RouteService(line.id(), dir, 0));
        copy.adopted = first.adopted.copy();
        first.mileage.forEach(m -> copy.mileage.add(m.copy()));
        if (reversed) {
            // keep the drawn path, only the registered mileage direction flips
            var marks = new ArrayList<>(copy.mileage);
            copy.mileage.clear();
            for (int i = 0; i < marks.size(); i++) {
                var m = marks.get(i).copy();
                m.millimetres = marks.get(marks.size() - 1 - i).millimetres;
                copy.mileage.add(m);
            }
        }
        doc.routes.add(copy);
    }

    private static List<SurveyDocument> shared(RouteService.Direction dir, boolean reversed) {
        var docs = corridor(RouteService.Direction.DOWN, false, 2);
        addLine(docs, 0, dir, reversed);
        addLine(docs, 1, dir, reversed);
        return docs;
    }

    @Test
    void twoLinesSameDirectionShareAnEndWithoutErrors() {
        var p = project(shared(RouteService.Direction.DOWN, false));
        for (String number : List.of("X", "XF")) {
            var end = endByNumber(p, number);
            assertEquals(2, end.lineIds().size(), number);
            assertEquals("", end.issue(), number);
            assertEquals("下行", end.departingBand(), number);
            assertEquals("下行", end.receivingBand(), number);
        }
        assertFalse(p.station.problem(endByNumber(p, "X").gate()).contains("多条正线"));
    }

    @Test
    void oppositeDirectionOnTheSameEndIsReported() {
        var p = project(shared(RouteService.Direction.UP, true));
        assertFalse(endByNumber(p, "X").issue().isEmpty());
    }

    @Test
    void singleAndDoubleOnTheSameEndIsReported() {
        var p = project(shared(RouteService.Direction.BOTH, false));
        assertTrue(endByNumber(p, "X").issue().contains("混用"), endByNumber(p, "X").issue());
    }

    @Test
    void unmarkedCardIsIgnoredButNoMeasuredDirectionIsAnError() {
        var docs = shared(RouteService.Direction.UP, false);
        for (var doc : docs) doc.routes.getLast().mileage.clear();
        var p = project(docs);
        var x = endByNumber(p, "X");
        assertEquals("", x.issue());
        assertEquals("下行", x.receivingBand());
        assertEquals(1, x.lineIds().size());
        for (var doc : docs) doc.routes.getFirst().mileage.clear();
        var missing = project(docs);
        assertTrue(endByNumber(missing, "X").issue().contains("公里标"));
        assertTrue(Station6502.signalProblems(missing).stream().anyMatch(s -> s.contains("公里标")));
        var error = assertThrows(IllegalArgumentException.class, () -> CbiInterlockingTable.generate(missing));
        assertTrue(error.getMessage().contains("公里标"), error::getMessage);
    }

    @Test
    void opposingMileageWithTheSameDeclaredHeadingCannotHideAConflict() {
        var p = project(shared(RouteService.Direction.DOWN, true));
        assertTrue(endByNumber(p, "X").issue().contains("方向冲突"));
        assertTrue(p.plan.ways.values().stream().filter(w -> w.block())
                .allMatch(w -> !p.station.blockIssue(w).isEmpty()));
    }

    @Test
    void sharedSingleTrackUsesOppositeBandsForOppositeMovements() {
        var docs = corridor(RouteService.Direction.BOTH, false, 2);
        for (int i = 0; i < 2; i++) {
            addLine(docs, i, RouteService.Direction.BOTH, false);
            RouteMileage.reverseInPlace(docs.get(i).routes.getLast());
        }
        var p = project(docs);
        var x = endByNumber(p, "X");
        assertEquals("", x.issue());
        assertEquals(2, x.lineIds().size());
        assertEquals(StationDesign.LineLayout.SINGLE, x.layout());
        assertEquals("下行", x.receivingBand());
        assertEquals("上行", x.departingBand());
        var bands = new HashSet<String>();
        for (var w : p.plan.ways.values()) if (w.block()) bands.add(p.station.blockBand(w));
        assertEquals(Set.of("上行", "下行"), bands);
    }

    @Test
    void mixedLayoutsOnTheIntervalAloneAreRejectedInBothDirections() {
        var docs = corridor(RouteService.Direction.DOWN, false, 2);
        addLine(docs, 1, RouteService.Direction.BOTH, false);
        var p = project(docs);
        assertEquals("", endByNumber(p, "X").issue());
        var blocks = p.plan.ways.values().stream().filter(w -> w.block()).toList();
        assertFalse(blocks.isEmpty());
        for (var block : blocks) {
            assertTrue(p.station.blockIssue(block).contains("混用"));
            assertEquals("", p.station.blockBand(block));
        }
    }

    @Test
    void doubleTrackReverseRunningKeepsItsBandAtTheCbiBoundary() {
        var p = project(shared(RouteService.Direction.DOWN, false));
        var table = CbiInterlockingTable.generate(p);
        var xf = endByNumber(p, "XF").gate();
        assertTrue(p.plan.ways.values().stream().anyMatch(w -> w.block() && w.to().equals(xf)
                && p.station.blockDirection(w).equals("上行") && p.station.blockBand(w).equals("下行")));
        var reverse = table.routes().values().stream()
                .filter(r -> r.trainRoute() && !r.guiding() && r.startPort().signalId().equals(xf)).toList();
        assertFalse(reverse.isEmpty());
        for (var route : reverse) assertEquals("下行", route.direction());
    }

    @Test
    void singleTrackGStartsAtBWithoutRegisteringTheDoubleTrackEntranceA() {
        var a = UUID.randomUUID();
        var g = UUID.randomUUID();
        var doc = SurveyFixtures.document(a);
        doc.station = UUID.randomUUID();
        doc.lines.add(new Line(g, "G线"));
        var ab = SurveyFixtures.rail("ab", 0, 100, "a", "fork", 0, 100);
        var c = SurveyFixtures.rail("c", 0, 100, "fork", "c", 100, 200);
        var branch = SurveyFixtures.rail("g", 0, 100, "fork", "g", 100, 200);
        var de = SurveyFixtures.rail("de", 0, 200, "d", "f", 200, 0);
        var b = ab.point(50);
        doc.map = new SurveyRails(List.of(ab, c, branch, de), List.of(
                new Gate(ab.point(0), true, SignalKind.ENTRY, UUID.randomUUID(), "A"),
                new Gate(c.point(100), false, SignalKind.ENTRY, UUID.randomUUID(), "C"),
                new Gate(branch.point(100), false, SignalKind.ENTRY, UUID.randomUUID(), "G"),
                new Gate(de.point(0), true, SignalKind.ENTRY, UUID.randomUUID(), "D"),
                new Gate(de.point(200), false, SignalKind.ENTRY, UUID.randomUUID(), "F")),
                Set.of("ab+>c+", "ab+>g+", "c->ab-", "g->ab-"));
        main(doc, a, RouteService.Direction.DOWN, ab.point(0), c.point(100), b);
        main(doc, a, RouteService.Direction.UP, de.point(0), de.point(200), de.point(100));
        main(doc, g, RouteService.Direction.BOTH, b, branch.point(100), b);
        var p = Phase1MultiAreaTest.configured(List.of(doc), List.of(doc.id()));
        for (String number : List.of("A", "C", "D", "F", "G")) {
            var end = endByNumber(p, number);
            assertEquals("", end.issue(), number);
            assertEquals(Set.of(number.equals("G") ? g : a), end.lineIds(), number);
            assertEquals(number.equals("G") ? StationDesign.LineLayout.SINGLE
                    : StationDesign.LineLayout.DOUBLE, end.layout(), number);
        }

        // The two lines still share B to the fork, even though they share no gate.
        var marks = doc.routes.getLast().mileage;
        marks.getFirst().millimetres = marks.getLast().millimetres + 150_000;
        var conflict = Phase1MultiAreaTest.configured(List.of(doc), List.of(doc.id()));
        assertTrue(endByNumber(conflict, "G").issue().contains("方向冲突"));
        assertEquals("", endByNumber(conflict, "D").issue());
    }

    private static void main(SurveyDocument doc, UUID line, RouteService.Direction direction,
                             Point from, Point to, Point centre) {
        var route = new Route(new RouteService(line, direction, 0));
        route.adopted = new RoutePlan();
        route.adopted.start = new Waypoint(from);
        route.adopted.end = new Waypoint(to);
        route.adopted.path = doc.map.path(List.of(from, to));
        assertFalse(route.path().isEmpty());
        route.centres.add(new Located(centre));
        Station6502Test.markEnds(route);
        doc.routes.add(route);
    }

    @Test
    void sharedEndUsesTheUnionOfServices() {
        var p = project(shared(RouteService.Direction.DOWN, false));
        assertEquals(StationDesign.LineLayout.DOUBLE, endByNumber(p, "X").layout());
    }
}
