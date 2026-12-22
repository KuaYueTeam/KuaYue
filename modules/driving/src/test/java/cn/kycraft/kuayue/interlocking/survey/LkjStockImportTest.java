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
        UUID line = UUID.randomUUID();
        var result = new ArrayList<SurveyDocument>();
        for (int n = 0; n < 2; n++) {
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
            d.map = new SurveyRails(List.of(approach, main, side, tail), gates, turns);
            for (var dir : List.of(RouteService.Direction.DOWN, RouteService.Direction.UP)) {
                boolean up = dir == RouteService.Direction.UP;
                var r = new Route(new RouteService(line, dir, 0)); r.adopted = new RoutePlan();
                r.adopted.path = up ? List.of(new Leg(tail.edge(),20,0),new Leg(main.edge(),100,0),new Leg(approach.edge(),40,20))
                        : List.of(new Leg(approach.edge(),20,40),new Leg(main.edge(),0,100),new Leg(tail.edge(),0,20));
                r.adopted.start = new Waypoint(up ? tail.point(20) : approach.point(20));
                r.adopted.end = new Waypoint(up ? approach.point(20) : tail.point(20));
                r.centres.add(new Located(main.point(50)));
                var mark = new MileageMark(); mark.point = r.startPoint(); mark.millimetres = up ? 20_000_000 : 10_000_000; r.mileage.add(mark);
                d.routes.add(r);
            }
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

    @Test void stockCentresUseSameEntryCorrectionInBothDirectionsWithEitherSign() {
        for (double length : List.of(80d, 100d, 180d)) {
            var documents = papers(length);
            var before = documents.stream().map(SurveyDocument::copy).toList();
            var project = LkjSurveyImportTest.append(LkjData.Project.empty("站中心修正"), documents);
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
                    assertEquals(sideEntry.at() + mainCentre.at() - mainEntry.at() + length - 100, sideCentre.at(), 1e-9);
                    assertEquals(main.stations().size(), side.stations().size());
                    assertEquals(sideExit.at(), sideCentre.alignmentAt());
                    assertEquals(sideExit.id(), sideCentre.alignmentSignalId());
                }
            }
            assertEquals(before, documents, "do not move surveyed main-line centre points");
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
        assertEquals(190, centre(runtime, docs.getLast().stationId()).from());
        for (int tick = 39; tick <= 85; tick++) runtime.speed(tick, 20);
        assertEquals(195, runtime.snapshot().position());
        assertEquals(-5, centre(runtime, docs.getLast().stationId()).from() - runtime.snapshot().position());
        assertEquals("站1", centre(runtime, docs.getLast().stationId()).name());
    }

    private static LkjRuntime.Mark centre(LkjRuntime runtime, UUID station) {
        return runtime.snapshot().marks().stream().filter(m -> m.kind().equals("station") && m.id().equals(station))
                .findFirst().orElseThrow();
    }
}
