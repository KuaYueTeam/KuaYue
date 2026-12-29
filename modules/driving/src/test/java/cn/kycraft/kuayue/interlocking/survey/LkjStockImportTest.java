package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;
import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.LkjRuntime;
import java.util.*;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class LkjStockImportTest {
    static List<SurveyDocument> papers(double sideLength) {
        return papers(sideLength, 2);
    }

    private static List<SurveyDocument> papers(double sideLength, int count) {
        return papers(sideLength, count, false);
    }

    static List<SurveyDocument> papers(double sideLength, int count, boolean separate) {
        UUID line = UUID.randomUUID();
        var result = new ArrayList<SurveyDocument>();
        for (int n = 0; n < count; n++) {
            var d = new SurveyDocument(); d.id = UUID.randomUUID(); d.station = UUID.randomUUID(); d.name = "站" + n;
            d.lines.add(new Line(line, "实测线"));
            double x = n * 140;
            var approach = new Rail("join" + n, "end" + n, "fork" + n, 20, 40, List.of(new Vec3(x,0,0),new Vec3(x+20,0,0)));
            var main = rail("m" + n, "fork" + n, "merge" + n, 100, x + 20, x + 120);
            var side = rail("s" + n, "fork" + n, "merge" + n, sideLength, x + 20, x + 120);
            var tail = rail("join" + (n + 1), "merge" + n, "end" + (n + 1), 20, x + 120, x + 140);
            var gates = new ArrayList<Gate>();
            gates.add(gate(approach, 5, true, SignalKind.BLOCK, "A"));
            gates.add(gate(approach, 10, true, SignalKind.ENTRY, "X"));
            gates.add(gate(tail, 15, false, SignalKind.BLOCK, "XA"));
            gates.add(gate(tail, 10, false, SignalKind.ENTRY, "SX"));
            for (var r : List.of(main, side)) {
                gates.add(gate(r, 10, false, SignalKind.EXIT, "XS" + r.edge()));
                gates.add(gate(r, r.hi() - 10, true, SignalKind.EXIT, "S" + r.edge()));
                var stock = new Stock(); stock.id = UUID.randomUUID(); stock.name = r == main ? "1" : "3";
                stock.point = r.point(r.hi() / 2); stock.path = List.of(new Leg(r.edge(), 10, r.hi() - 10));
                d.stocks.add(stock);
            }
            var turns = new HashSet<String>();
            for (var stockRail : List.of(main, side)) {
                turns.add(approach.edge()+"+>"+stockRail.edge()+"+");
                turns.add(stockRail.edge()+"+>"+tail.edge()+"+");
                turns.add(tail.edge()+"->"+stockRail.edge()+"-");
                turns.add(stockRail.edge()+"->"+approach.edge()+"-");
            }
            var rails = new ArrayList<>(List.of(approach, main, side, tail));
            var r = new Route(new RouteService(line, !separate, 0));
            r.adopted = new RoutePlan();
            r.adopted.path = List.of(new Leg(approach.edge(), 20, 40),
                    new Leg(main.edge(), 0, 100), new Leg(tail.edge(), 0, 20));
            r.adopted.start = new Waypoint(approach.point(20));
            r.adopted.end = new Waypoint(tail.point(20));
            d.centres.add(new Located(main.point(50)));
            d.centres.add(new Located(side.point(sideLength / 2)));
            r.mileage.add(SurveyFixtures.mark(r.startPoint(), 10_000_000L + n * 140_000L));
            r.mileage.add(SurveyFixtures.mark(r.endPoint(), 10_140_000L + n * 140_000L));
            d.routes.add(r);
            if (separate) {
                var west = new Rail("up" + n, "w" + n, approach.b(), 20, 40, approach.shape());
                var east = new Rail("up" + (n + 1), tail.a(), "e" + n, 0, 20, tail.shape());
                rails.addAll(List.of(west, east));
                gates.add(gate(west, 5, true, SignalKind.BLOCK, "B"));
                gates.add(gate(west, 10, true, SignalKind.ENTRY, "XF"));
                gates.add(gate(east, 15, false, SignalKind.BLOCK, "SA"));
                gates.add(gate(east, 10, false, SignalKind.ENTRY, "S"));
                for (var stock : List.of(main, side)) {
                    turns.add(west.edge() + "+>" + stock.edge() + "+");
                    turns.add(stock.edge() + "+>" + east.edge() + "+");
                    turns.add(east.edge() + "->" + stock.edge() + "-");
                    turns.add(stock.edge() + "->" + west.edge() + "-");
                }
                var up = new Route(r.service);
                up.adopted = new RoutePlan();
                up.adopted.start = new Waypoint(east.point(20));
                up.adopted.end = new Waypoint(west.point(20));
                up.adopted.path = List.of(new Leg(east.edge(), 20, 0),
                        new Leg(side.edge(), sideLength, 0), new Leg(west.edge(), 40, 20));
                up.mileage.add(SurveyFixtures.mark(up.startPoint(), 20_000_000L + n * 120_000L));
                up.mileage.add(SurveyFixtures.mark(up.endPoint(), 19_880_000L + n * 120_000L));
                d.routes.add(up);
            }
            d.map = new SurveyRails(rails, gates, turns);
            result.add(d);
        }
        return result;
    }
    static Rail rail(String edge,String a,String b,double length,double x,double y) {
        return new Rail(edge,a,b,0,length,List.of(new Vec3(x,0,0),new Vec3(y,0,0)));
    }
    static Gate gate(Rail rail,double at,boolean forward,SignalKind kind,String number) {
        return new Gate(rail.point(rail.lo()+at),forward,kind,UUID.randomUUID(),number);
    }

    @Test
    void shorteningDropsOnlyGeneratedStockPathsFromTheExcludedStation() {
        var docs = papers(180, 3);
        var project = LkjSurveyImportTest.reviewed(LkjData.Project.empty("股道"), docs);
        var options = LkjSurveyImport.options(docs);
        var up = LkjData.LineDirection.UP;
        var down = LkjData.LineDirection.DOWN;
        var full = LkjSurveyImport.append(project,
                options.stream().filter(o -> o.direction() == up && o.length() == 420).findFirst().orElseThrow().id(),
                options.stream().filter(o -> o.direction() == down && o.length() == 420).findFirst().orElseThrow().id(), "");
        var normal = full.journeys().getFirst();
        var shortenUp = options.stream().filter(o -> o.direction() == up && o.length() == 280
                && o.endStationId().equals(docs.getFirst().stationId())).findFirst().orElseThrow();
        var shortenDown = options.stream().filter(o -> o.direction() == down && o.length() == 280
                && o.startStationId().equals(docs.getFirst().stationId())).findFirst().orElseThrow();
        var shortTrip = LkjSurveyImport.refresh(full, shortenUp.id(), shortenDown.id(), normal.id());
        assertEquals(6, shortTrip.routes().size());
        for (var route : shortTrip.routes()) {
            assertTrue(shortTrip.survey().path(route.id()).isPresent());
            assertTrue(route.tracks().stream().noneMatch(t -> t.stationId().equals(docs.getLast().stationId())));
            assertTrue(route.connections().stream().flatMap(c -> c.choices().stream())
                    .allMatch(c -> shortTrip.route(c.routeId()).isPresent()));
        }
        var side = full.route(normal.downRouteId()).orElseThrow().tracks().stream()
                .filter(t -> !t.mainLine() && t.stationId().equals(docs.getLast().stationId())).findFirst().orElseThrow();
        var edited = LkjProjectEdits.edit(full, side.pathRouteId(), LkjProjectEdits.Kind.LIMIT, -1,
                Map.of("from", "0", "to", "180", "kmh", "60"));
        assertThrows(IllegalArgumentException.class,
                () -> LkjSurveyImport.refresh(edited, shortenUp.id(), shortenDown.id(), normal.id()));
    }

    @Test
    void resurveyKeepsPendingStockForEditingWithoutExportingItsOldLkjPath() throws Exception {
        var docs = papers(180);
        var d = docs.getFirst();
        var rails = d.map.rails;
        var cuts = List.of(rails.getFirst().point(20), rails.getLast().point(20));
        var entries = new ArrayList<>(d.map.gates);
        entries.removeIf(Gate::entry);
        entries.add(new Gate(cuts.getFirst(), true, SignalKind.ENTRY, UUID.randomUUID(), "X0"));
        entries.add(new Gate(cuts.getLast(), false, SignalKind.ENTRY, UUID.randomUUID(), "S0"));
        var now = new SurveyRails(rails, entries, List.of(), d.map.turns, Map.of(), List.of());
        var before = new ArrayList<>(rails);
        var oldSide = new Rail("s0", "fork0", "merge0", 0, 180,
                List.of(new Vec3(20, 0, 0), new Vec3(70, 0, 8), new Vec3(120, 0, 0)));
        before.set(2, oldSide);
        var gates = now.gates.stream().map(g -> !g.point().edge().equals("s0") ? g
                : gate(oldSide, g.point().at(), g.forward(), SignalKind.EXIT, "S")).toList();
        d.map = new SurveyRails(before, gates, List.of(), now.turns, Map.of(), cuts);
        d.stocks.getLast().point = oldSide.point(90);
        for (var r : d.routes) r.adopted.via.add(new Waypoint(rails.get(1).point(50)));
        var sheet = new StationSheet(d);
        sheet.document.map = now;
        sheet.revalidate(now, d.map);
        docs.set(0, sheet.snapshot());
        var pending = docs.getFirst().stocks.getLast();
        assertTrue(pending.pending);
        assertFalse(pending.path.isEmpty());
        assertTrue(docs.getFirst().routes.stream().noneMatch(Route::pending));

        var p = LkjSurveyImportTest.append(LkjData.Project.empty("侧线改线"), docs);
        for (var r : p.routes()) {
            p = LkjProjectEdits.edit(p, r.id(), LkjProjectEdits.Kind.LIMIT, -1,
                    Map.of("from", "0", "to", Double.toString(r.length()), "kmh", "80"));
        }
        var loaded = LkjDataCodec.load(LkjDataCodec.compile(p));
        assertTrue(loaded.valid());
        var tracks = loaded.data().routes().stream().flatMap(r -> r.tracks().stream()).toList();
        assertFalse(tracks.stream().anyMatch(t -> pending.id.equals(t.stockId())));
        assertEquals(4, loaded.data().routes().size(), "the opposite station still has its two alternatives");
        assertEquals(2, tracks.stream().filter(t -> t.mainLine() && d.station.equals(t.stationId())).count());
        assertEquals(d.stocks.getLast().path, pending.path);

        sheet.document.stocks.getLast().point = rails.get(2).point(90);
        sheet.revalidate(now, now);
        docs.set(0, sheet.snapshot());
        assertFalse(docs.getFirst().stocks.getLast().pending);
        var rebound = LkjSurveyImportTest.append(LkjData.Project.empty("已重绑"), docs);
        assertEquals(2, rebound.routes().stream().flatMap(r -> r.tracks().stream())
                .filter(t -> pending.id.equals(t.stockId()) && t.pathRouteId() != null).count());
    }

    @Test
    void pendingStockReservesItsNumberAndCannotOfferASiding() {
        var docs = papers(180);
        var d = docs.getFirst();
        var side = d.stocks.removeLast();
        d.stocks.addFirst(side);
        side.pending = true;
        d.stocks.getLast().name = "正线";
        var p = LkjSurveyImportTest.append(LkjData.Project.empty("股道号"), docs);
        var main = p.route(p.journeys().getFirst().upRouteId()).orElseThrow();
        var tracks = main.tracks().stream().filter(t -> d.station.equals(t.stationId())).toList();
        assertEquals(1, tracks.size());
        assertEquals(2, tracks.getFirst().number());
        assertTrue(main.connections().stream().noneMatch(c -> c.kind() == LkjData.ChoiceKind.SIDING
                && c.switchSignalId().equals(tracks.getFirst().entrySignalId())));
    }

    @Test
    void aRequiredPendingStockCannotBeSilentlySkipped() {
        var docs = papers(180);
        var d = docs.getFirst();
        var main = d.stocks.getFirst();
        main.pending = true;
        var via = new Waypoint(main.point);
        via.stock = main.id;
        d.routes.getFirst().adopted.via.add(via);
        var failure = assertThrows(IllegalArgumentException.class,
                () -> LkjSurveyImportTest.append(LkjData.Project.empty("正线经由"), docs));
        assertTrue(failure.getMessage().contains("核对正线经由"));
    }

    @Test void importsActualStockPathsAndKeepsDirectionalCoordinatesAndIdentity() throws Exception {
        var documents = papers(80);
        var before = documents.stream().map(SurveyDocument::copy).toList();
        var p = LkjSurveyImportTest.append(LkjData.Project.empty("股道"), documents);
        assertEquals(before, documents);
        assertEquals(6, p.routes().size()); // two entries and two station alternatives in each direction
        var journey = p.journeys().getFirst();
        for (UUID entryId : List.of(journey.upRouteId(),journey.downRouteId())) {
            var r = p.route(entryId).orElseThrow();
            assertEquals(4,r.tracks().size());
            for (var t : r.tracks()) {
                var actual = p.route(t.pathRouteId()).orElseThrow();
                assertEquals(t.mainLine() ? 280 : 260, actual.length());
                assertEquals(t.mainLine() ? 0 : -20,t.correctionDistance());
                assertEquals(10,t.entryDistance()); assertEquals(10,t.exitDistance());
                var exit = actual.signals().stream().filter(s -> s.id().equals(t.exitSignalId())).findFirst().orElseThrow();
                assertEquals(t.to(),exit.at());
                assertTrue(r.signals().stream().anyMatch(s -> s.id().equals(t.entrySignalId())));
                assertEquals(t.mainLine(),r.id().equals(t.pathRouteId()));
            }
            assertEquals(2,r.connections().size());
        }
        var upStocks = p.route(journey.upRouteId()).orElseThrow().tracks().stream().map(LkjData.Track::stockId).collect(java.util.stream.Collectors.toSet());
        assertEquals(upStocks,p.route(journey.downRouteId()).orElseThrow().tracks().stream().map(LkjData.Track::stockId).collect(java.util.stream.Collectors.toSet()));
        assertEquals(p,LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(p)));
    }

    @Test void compilesEveryMainAndStockPathAndRetainsExplicitJourneyEntries() throws Exception {
        var p = LkjSurveyImportTest.append(LkjData.Project.empty("完整编译"),papers(180));
        for (var r : p.routes()) p = LkjProjectEdits.edit(p, r.id(), LkjProjectEdits.Kind.LIMIT, -1, java.util.Map.ofEntries(java.util.Map.entry("from", "0"), java.util.Map.entry("to", Double.toString(r.length())), java.util.Map.entry("kmh", "80")));
        var issues = LkjValidator.check(p).stream().filter(i -> i.severity() == LkjData.Severity.ERROR).toList();
        assertTrue(issues.isEmpty(),issues.toString());
        var load = LkjDataCodec.load(LkjDataCodec.compile(p));
        assertTrue(load.valid());
        var loaded = load.data();
        assertEquals(p.journeys(),loaded.journeys()); assertEquals(p.routes(),loaded.routes());
        assertTrue(loaded.route(p.journeys().getFirst().number()).isEmpty());
        assertEquals(p.journeys().getFirst().upRouteId(),loaded.route(p.journeys().getFirst().number(),LkjData.LineDirection.UP).orElseThrow().id());
    }

    @Test void missingSideExitDoesNotProduceAZeroCorrectionOrSelectablePath() {
        var docs = papers(180); var d = docs.getFirst();
        d.map = new SurveyRails(d.map.rails,d.map.gates.stream().filter(g -> !g.point().edge().equals("s0") || !g.forward()).toList(),d.map.turns);
        var p = LkjSurveyImportTest.append(LkjData.Project.empty("缺失"),docs);
        var down = p.route(p.journeys().getFirst().downRouteId()).orElseThrow();
        var track = down.tracks().stream().filter(t -> t.stationId().equals(d.station) && !t.mainLine()).findFirst().orElseThrow();
        assertNull(track.exitSignalId()); assertNull(track.correctionDistance());
        assertTrue(LkjValidator.check(p).stream().anyMatch(e -> e.location().contains("股道")));
        assertTrue(down.connections().stream().flatMap(c -> c.choices().stream()).noneMatch(c -> c.routeId().equals(track.pathRouteId())));
    }

    @Test void stockEditorUsesActualPathForSideExitAndPreservesAlignmentIdentity() {
        var p = LkjSurveyImportTest.append(LkjData.Project.empty("编辑"),papers(180));
        var r = p.route(p.journeys().getFirst().downRouteId()).orElseThrow();
        var row = LkjProjectEdits.rows(p,r.id()).stream().filter(v -> v.kind() == LkjProjectEdits.Kind.TRACK && v.values().get(1).equals("3")).findFirst().orElseThrow();
        var changed = LkjProjectEdits.edit(p, r.id(), row.kind(), row.index(), cn.kycraft.kuayue.driving.data.LkjRecordSchema.displayFields(row.kind(), row.values()));
        assertEquals(r.tracks(),changed.route(r.id()).orElseThrow().tracks());
        assertEquals(80,r.tracks().stream().filter(t -> !t.mainLine()).findFirst().orElseThrow().correctionDistance());
    }

    @Test void stockCentresUseMeasuredPositionsInBothDirectionsRegardlessOfExitDifference() {
        for (double length : List.of(80d, 100d, 180d)) {
            var documents = papers(length);
            var before = documents.stream().map(SurveyDocument::copy).toList();
            var project = LkjSurveyImportTest.append(LkjData.Project.empty("逐股站中心"), documents);
            var journey = project.journeys().getFirst();
            for (var id : List.of(journey.upRouteId(), journey.downRouteId())) {
                var main = project.route(id).orElseThrow();
                for (var track : main.tracks()) {
                    if (track.mainLine()) continue;
                    var side = project.route(track.pathRouteId()).orElseThrow();
                    var mainCentre = main.stations().stream().filter(s -> s.stationId().equals(track.stationId())).findFirst().orElseThrow();
                    var sideCentre = side.stations().stream().filter(s -> s.stationId().equals(track.stationId())).findFirst().orElseThrow();
                    var mainEntry = main.signals().stream().filter(s -> s.id().equals(track.entrySignalId())).findFirst().orElseThrow();
                    var sideEntry = side.signals().stream().filter(s -> s.id().equals(track.entrySignalId())).findFirst().orElseThrow();
                    var sideExit = side.signals().stream().filter(s -> s.id().equals(track.exitSignalId())).findFirst().orElseThrow();
                    assertEquals(10 + 50, mainCentre.at() - mainEntry.at(), 1e-9);
                    assertEquals(10 + length / 2, sideCentre.at() - sideEntry.at(), 1e-9);
                    assertEquals(length - 100, track.correctionDistance(), 1e-9);
                    assertEquals(main.stations().size(), side.stations().size());
                    assertEquals(sideExit.at(), sideCentre.alignmentAt());
                    assertEquals(sideExit.id(), sideCentre.alignmentSignalId());
                }
            }
            assertEquals(before, documents, "do not move surveyed main-line centre points");
        }
    }

    @Test void anUnmarkedStockNeverGetsTheAdjacentMainCentre() {
        var docs = papers(80);
        var station = docs.getLast();
        station.centres.removeIf(c -> c.point.edge().equals("s1"));
        var project = LkjSurveyImportTest.append(LkjData.Project.empty("未标侧线"), docs);
        var journey = project.journeys().getFirst();
        for (var id : List.of(journey.upRouteId(), journey.downRouteId())) {
            var main = project.route(id).orElseThrow();
            var track = main.tracks().stream().filter(t -> !t.mainLine() && t.stationId().equals(station.station))
                    .findFirst().orElseThrow();
            assertEquals(-20, track.correctionDistance());
            assertEquals(2, main.stations().size());
            var side = project.route(track.pathRouteId()).orElseThrow();
            assertEquals(1, side.stations().size());
            assertEquals(docs.getFirst().station, side.stations().getFirst().stationId());
        }
    }

    @Test void resurveyMovesOnlyTheMarkedSideCentreInItsOwnDirection() throws Exception {
        var docs = papers(80);
        var initial = LkjSurveyImportTest.append(LkjData.Project.empty("错位"), docs);
        var station = docs.getLast();
        var mark = station.centres.stream().filter(c -> c.point.edge().equals("s1")).findFirst().orElseThrow();
        mark.point = station.map.pointAt("s1", 31);
        var next = LkjSurveyImportTest.reviewed(initial, docs);
        var journey = next.journeys().getFirst();
        var pair = cn.kycraft.kuayue.driving.survey.LkjJourneyPlan.network(next).plan().adopted().get(journey.id());
        var updated = LkjSurveyImport.review(next, pair.up(), pair.down(), journey.id()).apply(List.of());
        var saved = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(updated));
        for (var id : List.of(journey.upRouteId(), journey.downRouteId())) {
            var main = saved.route(id).orElseThrow();
            assertEquals(initial.route(id).orElseThrow().stations(), main.stations());
            var track = main.tracks().stream().filter(t -> !t.mainLine() && t.stationId().equals(station.station))
                    .findFirst().orElseThrow();
            var side = saved.route(track.pathRouteId()).orElseThrow();
            var centre = side.stations().stream().filter(s -> s.stationId().equals(station.station))
                    .findFirst().orElseThrow();
            assertEquals(id.equals(journey.downRouteId()) ? 140 + 20 + 31 : 20 + 80 - 31, centre.at(), EPS);
            assertEquals(track.exitSignalId(), centre.alignmentSignalId());
            assertEquals(-20, track.correctionDistance());
        }
    }

    @Test void compiledStockCentreRemainsOnRuntimeAxisAfterSelectionAndPassingIt() throws Exception {
        var docs = papers(80);
        var project = LkjSurveyImportTest.append(LkjData.Project.empty("侧线运行"), docs);
        for (var route : project.routes()) project = LkjProjectEdits.edit(project, route.id(), LkjProjectEdits.Kind.LIMIT, -1, java.util.Map.ofEntries(java.util.Map.entry("from", "0"), java.util.Map.entry("to", Double.toString(route.length())), java.util.Map.entry("kmh", "80")));
        var load = LkjDataCodec.load(LkjDataCodec.compile(project));
        assertTrue(load.valid());
        var data = load.data();
        var runtime = new LkjRuntime(data);
        int start = data.stations().stream().filter(s -> s.id().equals(docs.getFirst().stationId()))
                .findFirst().orElseThrow().number();
        assertTrue(runtime.configure(1, start, 10, LkjData.LineDirection.DOWN).accepted());
        assertTrue(runtime.start(0, 20).accepted());
        for (int tick = 1; tick <= 38; tick++) runtime.speed(tick, 20);
        assertEquals(148, runtime.snapshot().position());
        assertEquals(210, centre(runtime, docs.getLast().stationId()).from());
        assertTrue(runtime.choose(LkjData.ChoiceKind.SIDING, 3).accepted());
        assertEquals(148, runtime.snapshot().position(), "selecting a stock must not move the train");
        assertEquals(200, centre(runtime, docs.getLast().stationId()).from());
        for (int tick = 39; tick <= 95; tick++) runtime.speed(tick, 20);
        assertEquals(205, runtime.snapshot().position());
        assertEquals(-5, centre(runtime, docs.getLast().stationId()).from() - runtime.snapshot().position());
        assertEquals("站1", centre(runtime, docs.getLast().stationId()).name());
    }

    private static LkjRuntime.Mark centre(LkjRuntime runtime, UUID station) {
        return runtime.snapshot().marks().stream().filter(m -> m.kind().equals("station") && m.id().equals(station))
                .findFirst().orElseThrow();
    }
}
