package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

/** Regression cases from the maintainer audit, expressed entirely as domain operations. */
class MaintainerRegressionTest {
    private static Rail rail(String edge, String a, String b, Vec3 start, Vec3 end) {
        return new Rail(edge, a, b, 0, start.distanceTo(end), List.of(start, end));
    }

    private static Route route(StationSheet sheet, UUID line, Rail rail) {
        var r = new Route(new RouteService(line, RouteService.Direction.DOWN, 0));
        r.adopted = new RoutePlan();
        r.adopted.start = new Waypoint(rail.point(0));
        r.adopted.end = new Waypoint(rail.point(rail.hi()));
        r.adopted.path = List.of(new Leg(rail.edge(), 0, rail.hi()));
        sheet.document.routes.add(r);
        return r;
    }

    private static MileageMark mark(Route r, Point point, long mm) {
        var mark = new MileageMark();
        mark.point = point;
        mark.millimetres = mm;
        r.mileage.add(mark);
        return mark;
    }

    @Test
    void extendingAReferencedStockInvalidatesItsAdoptedRoute() throws Exception {
        var stem = rail("stem", "a", "j", new Vec3(0, 64, 0), new Vec3(10, 64, 0));
        var left = rail("left", "j", "b", new Vec3(10, 64, 0), new Vec3(20, 64, 0));
        var right = rail("right", "j", "c", new Vec3(10, 64, 0), new Vec3(20, 64, 10));
        var map =
                new SurveyRails(
                        List.of(stem, left, right),
                        List.of(),
                        Set.of("stem+>left+", "stem+>right+"));
        var sheet = new StationSheet();
        sheet.document.map = map;
        var stock = new Stock();
        stock.name = "I";
        stock.point = stem.point(5);
        stock.pins = List.of(stock.point);
        stock.path = List.of(new Leg("stem", 0, 10));
        sheet.document.stocks.add(stock);
        var route = route(sheet, UUID.randomUUID(), stem);
        var via = new Waypoint();
        via.stock = stock.id;
        route.adopted.via.add(via);
        route.adopted.path = List.of(new Leg("stem", 0, 10), new Leg("right", 0, right.hi()));
        var method =
                StationSheet.class.getDeclaredMethod(
                        "track",
                        SurveyRails.class,
                        Point.class,
                        String.class,
                        Vec3.class,
                        boolean.class);
        method.setAccessible(true);
        method.invoke(sheet, map, left.point(5), "I", new Vec3(1, 0, 0), true);
        assertTrue(
                stock.path.stream().anyMatch(l -> l.edge().equals("left")),
                "extension really happened");
        assertTrue(
                route.pending(),
                "changed stock invalidates the adopted route using the old branch");
    }

    @Test
    void visitSnapshotDoesNotRetainCallerOwnedSheet() {
        var document = new SurveyDocument();
        document.id = UUID.randomUUID();
        document.name = "Original";
        var sheet = new StationSheet(document);
        var route = new Route(new RouteService(UUID.randomUUID(), RouteService.Direction.DOWN, 0));
        var visit = new PaperNetwork.Visit(sheet, route);
        document.name = "Changed constructor input";
        sheet.document.name = "Changed caller-owned sheet";
        assertEquals("Original", visit.sheet().document.name);
    }

    @Test
    void automaticAnnotationsRemainWithTheirOwnInterval() {
        checkAutomaticAnnotations(true);
    }

    @Test
    void unboundAnnotationsAreAssignedByPhysicalLocation() {
        checkAutomaticAnnotations(false);
    }

    private void checkAutomaticAnnotations(boolean bound) {
        var line = UUID.randomUUID();
        var ab = rail("ab", "a_out", "b_in", new Vec3(10, 64, 0), new Vec3(20, 64, 0));
        var bc = rail("bc", "b_out", "c_in", new Vec3(30, 64, 0), new Vec3(40, 64, 0));
        var interval = new StationSheet();
        interval.id();
        var intervalMap =
                new SurveyRails(
                        List.of(ab, bc),
                        List.of(
                                new Gate(ab.point(0), true, SignalKind.ENTRY),
                                new Gate(ab.point(10), false, SignalKind.ENTRY),
                                new Gate(bc.point(0), true, SignalKind.ENTRY),
                                new Gate(bc.point(10), false, SignalKind.ENTRY)),
                        Set.of());
        interval.document.map = intervalMap;
        var annotationAB = route(interval, line, ab);
        mark(annotationAB, ab.point(5), 1000000);
        var annotationBC = route(interval, line, bc);
        var markBC = mark(annotationBC, bc.point(5), 2000000);
        RouteEdits.automatic(annotationAB);
        RouteEdits.automatic(annotationBC);
        if (!bound) {
            annotationAB.section = null;
            annotationBC.section = null;
            annotationAB.mileage.add(markBC.copy());
            interval.document.routes.remove(annotationBC);
            annotationBC.mileage.clear();
        }
        if (bound) {
            interval.activate(line);
            interval.selectVisitAt(bc.point(5));
            assertSame(annotationBC, interval.visit(false));
            interval.selectVisitAt(ab.point(5));
            assertSame(annotationAB, interval.visit(false));
            interval.selectVisitAt(new Point("missing", 5, new Vec3(50, 64, 50)));
            assertNull(
                    interval.visit(false),
                    "unknown location cannot silently select the first section");
        }
        var a =
                station(
                        "A",
                        line,
                        rail("a", "a_in", "a_out", new Vec3(0, 64, 0), new Vec3(10, 64, 0)),
                        null,
                        ab.point(0));
        var b =
                station(
                        "B",
                        line,
                        rail("b", "b_in", "b_out", new Vec3(20, 64, 0), new Vec3(30, 64, 0)),
                        ab.point(10),
                        bc.point(0));
        var c =
                station(
                        "C",
                        line,
                        rail("c", "c_in", "c_out", new Vec3(40, 64, 0), new Vec3(50, 64, 0)),
                        bc.point(10),
                        null);
        var control = infer(List.of(a, b, c), interval, intervalMap, annotationAB, annotationBC);
        assertTrue(
                control.stream()
                        .allMatch(
                                v ->
                                        PaperMileage.calibration(v.state(), pathOf(v.state()))
                                                        .size()
                                                == 1));
        var reversed = infer(List.of(b, a, c), interval, intervalMap, annotationAB, annotationBC);
        for (var v : reversed) {
            assertEquals(1, PaperMileage.calibration(v.state(), pathOf(v.state())).size());
            assertEquals(
                    pathOf(v.state()).getFirst().edge().equals("ab") ? 1000000 : 2000000,
                    v.state().mileage.getFirst().millimetres);
        }
        assertEquals(bound ? 1 : 2, annotationAB.mileage.size(), "query does not edit its source");
    }

    private static List<PaperNetwork.Visit> infer(
            List<PaperNetwork.Visit> order,
            StationSheet interval,
            SurveyRails map,
            Route ab,
            Route bc) {
        var network = new PaperNetwork(List.of());
        network.visits.addAll(order);
        network.visits.addAll(
                List.of(
                        PaperNetwork.Visit.inSnapshot(interval, ab),
                        PaperNetwork.Visit.inSnapshot(interval, bc)));
        var paths = new LinkedHashMap<PaperNetwork.Visit, List<Leg>>();
        for (var v : order) paths.put(v, pathOf(v.state()));
        var maps = new LinkedHashMap<StationSheet, SurveyRails>();
        for (var v : order) maps.put(v.source(), v.source().map());
        maps.put(interval, map);
        new IntervalInference(maps, paths).apply(network, paths);
        var inferred =
                network.visits.stream()
                        .filter(v -> v.source() == interval && v.state().adopted != null)
                        .toList();
        assertEquals(2, inferred.size());
        return inferred;
    }

    private static PaperNetwork.Visit station(
            String name, UUID line, Rail rail, Point sharedStart, Point sharedEnd) {
        var sheet = new StationSheet();
        sheet.id();
        sheet.document.station = UUID.randomUUID();
        sheet.document.name = name;
        var start =
                new Point(
                        rail.edge(),
                        0,
                        rail.xyz(0),
                        sharedStart == null ? name + "start" : sharedStart.key());
        var end =
                new Point(
                        rail.edge(),
                        rail.hi(),
                        rail.xyz(rail.hi()),
                        sharedEnd == null ? name + "end" : sharedEnd.key());
        sheet.document.map =
                new SurveyRails(
                        List.of(rail),
                        List.of(
                                new Gate(start, true, SignalKind.ENTRY),
                                new Gate(end, false, SignalKind.ENTRY)),
                        Set.of());
        var route = route(sheet, line, rail);
        route.adopted.start.point = start;
        route.adopted.end.point = end;
        return PaperNetwork.Visit.inSnapshot(sheet, route);
    }

    @Test
    void removingViaProducesAnEditablePreviewWithoutChangingAdoptedRoute() {
        var rail = rail("r", "a", "b", new Vec3(0, 64, 0), new Vec3(30, 64, 0));
        var sheet = new StationSheet();
        sheet.document.map =
                new SurveyRails(
                        List.of(rail),
                        List.of(
                                new Gate(rail.point(0), true, SignalKind.ENTRY),
                                new Gate(rail.point(30), false, SignalKind.ENTRY)),
                        Set.of());
        var line = UUID.randomUUID();
        sheet.activate(line);
        var route = route(sheet, line, rail);
        route.adopted.via.add(new Waypoint(rail.point(10)));
        route.adopted.via.add(new Waypoint(rail.point(20)));
        var adopted = route.copy();
        assertTrue(sheet.removeVia(rail.point(10)).contains("待采用径路"));
        assertEquals(adopted.via(), route.via());
        assertEquals(1, route.draft.via.size());
        RouteEdits.cancelPreview(route);
        assertEquals(adopted, route);
        sheet.removeVia(rail.point(10));
        sheet.adopt();
        assertEquals(1, route.via().size());
        assertEquals(rail.point(20), route.via().getFirst().point);
        assertNull(route.draft);
    }

    @Test
    void stockRemovalAndRenameMaintainReferencesAndDiscardStaleDrafts() {
        var sheet = new StationSheet();
        var stock = new Stock();
        stock.name = "I";
        sheet.document.stocks.add(stock);
        var route = new Route(new RouteService(UUID.randomUUID(), RouteService.Direction.DOWN, 0));
        route.adopted = new RoutePlan();
        route.adopted.path = List.of(new Leg("r", 0, 30));
        sheet.document.routes.add(route);
        var via = new Waypoint();
        via.stock = stock.id;
        via.name = "I";
        route.adopted.via.add(via);
        working(route).preview = route.adopted.path;
        StockEdits.rename(sheet, stock, "II");
        assertEquals("II", via.name);
        assertEquals("II", working(route).via.getFirst().name);
        StockEdits.remove(sheet, stock);
        assertTrue(sheet.document.stocks.isEmpty());
        assertTrue(route.pending());
        assertNull(route.draft);
        assertTrue(pathOf(route).isEmpty());
    }

    @Test
    void stockChangesInvalidateDraftOnlyReferencesAndLeaveOtherRoutesAlone() {
        var sheet = new StationSheet();
        var stock = new Stock();
        sheet.document.stocks.add(stock);
        var route = new Route(new RouteService(UUID.randomUUID(), RouteService.Direction.DOWN, 0));
        route.adopted = new RoutePlan();
        route.adopted.path = List.of(new Leg("old", 0, 30));
        sheet.document.routes.add(route);
        var pin = new Waypoint();
        pin.stock = stock.id;
        working(route).via.add(pin);
        route.draft.preview = route.adopted.path;
        var unrelated = new Route(route.service);
        sheet.document.routes.add(unrelated);
        var saved = unrelated.copy();
        StockEdits.replacePath(
                sheet,
                stock,
                List.of(new Point("new", 1, Vec3.ZERO)),
                List.of(new Leg("new", 0, 10)));
        assertFalse(route.pending());
        assertFalse(pathOf(route).isEmpty());
        assertNull(route.draft);
        assertEquals(saved, unrelated);
    }

    @Test
    void adjacencyCandidatesIncludeSharedAddressesAndOverlapsButExcludeOtherLines() {
        var line = UUID.randomUUID();
        var aRail = rail("a", "n1", "n2", Vec3.ZERO, new Vec3(10, 0, 0));
        var bRail = rail("b", "n2", "n3", new Vec3(10, 0, 0), new Vec3(20, 0, 0));
        var cut = new Point("boundary", 0, new Vec3(10, 0, 0));
        var a = station("A", line, aRail, null, cut);
        var b = station("B", line, bRail, cut, null);
        var overlap = station("Overlap", line, aRail, null, null);
        var otherLine = station("Other line", UUID.randomUUID(), aRail, null, null);
        var distant =
                station(
                        "Distant",
                        line,
                        rail("far", "x", "y", new Vec3(100, 0, 0), new Vec3(110, 0, 0)),
                        null,
                        null);
        var paths = new LinkedHashMap<PaperNetwork.Visit, List<Leg>>();
        for (var v : List.of(a, b, overlap, otherLine, distant)) paths.put(v, pathOf(v.state()));
        var candidates = new RouteAdjacency(paths).candidates(a);
        assertTrue(candidates.contains(b));
        assertTrue(candidates.contains(overlap));
        assertFalse(candidates.contains(otherLine));
        assertFalse(candidates.contains(distant));
    }
}
