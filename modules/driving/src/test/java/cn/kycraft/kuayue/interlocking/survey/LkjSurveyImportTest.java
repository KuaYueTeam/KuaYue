package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.*;

public class LkjSurveyImportTest {
    public static List<SurveyDocument> papers() {
        return papers(2);
    }

    public static List<SurveyDocument> papers(int count) {
        UUID downLine = UUID.randomUUID(), upLine = UUID.randomUUID();
        var result = new ArrayList<SurveyDocument>();
        for (int station = 0; station < count; station++) {
            var d = new SurveyDocument();
            d.id = UUID.randomUUID(); d.station = UUID.randomUUID(); d.name = "甲乙丙丁".substring(station, station + 1);
            d.lines.add(new Line(downLine, "下行实际线")); d.lines.add(new Line(upLine, "上行实际线"));
            var downRail = new Rail("down", "d" + station, "d" + (station + 1), station * 100, (station + 1) * 100,
                    List.of(new Vec3(station * 100, 0, 0), new Vec3((station + 1) * 100, 0, 0)));
            var upRail = new Rail("up", "u" + station, "u" + (station + 1), station * 150, (station + 1) * 150,
                    List.of(new Vec3(station * 100, 0, 10), new Vec3((station + 1) * 100, 0, 10)));
            d.map = new SurveyRails(List.of(downRail, upRail), List.of(
                    new Gate(downRail.point(station * 100 + 75), true, SignalKind.EXIT, UUID.randomUUID(), "S" + station),
                    new Gate(upRail.point(station * 150 + 25), false, SignalKind.EXIT, UUID.randomUUID(), "XS" + station),
                    new Gate(downRail.point(station * 100 + 50), true, SignalKind.BLOCK, UUID.randomUUID(), "T" + station)), Set.of());
            for (boolean up : List.of(false, true)) {
                var rail = up ? upRail : downRail;
                var r = new Route(new RouteService(up ? upLine : downLine, false, 0));
                double from = up ? rail.hi() : rail.lo(), to = up ? rail.lo() : rail.hi();
                r.adopted = new RoutePlan(); r.adopted.path = List.of(new Leg(rail.edge(), from, to));
                r.adopted.start = new Waypoint(rail.point(from)); r.adopted.end = new Waypoint(rail.point(to));
                d.centres.add(new Located(rail.point(rail.lo() + (rail.hi() - rail.lo()) / 4)));
                if (station == (up ? count - 1 : 0)) {
                    var mark = new MileageMark(); mark.point = rail.point(from); mark.millimetres = up ? 20_000_000 : 10_000_000;
                    r.mileage.add(mark);
                    r.mileage.add(SurveyFixtures.mark(rail.point(to), mark.millimetres + Math.round((to - from) * 1000)));
                }
                d.routes.add(r);
            }
            result.add(d);
        }
        return result;
    }

    public static void removeBlock(SurveyDocument sheet) {
        sheet.map = new SurveyRails(sheet.map.rails,
                sheet.map.gates.stream().filter(g -> g.kind() != SignalKind.BLOCK).toList(), sheet.map.turns);
    }

    static LkjData.Project reviewed(LkjData.Project old, List<SurveyDocument> docs) {
        var update = new LkjSurveyUpdate(old.survey(), docs);
        return old.withLibrary(update.apply(update.rows().stream().map(LkjSurveyUpdate.Row::proposed).toList()));
    }

    static LkjData.Project append(LkjData.Project old, List<SurveyDocument> docs) {
        var options = LkjSurveyImport.options(docs);
        var up = options.stream().filter(o -> o.direction() == LkjData.LineDirection.UP).findFirst().orElseThrow();
        var down = options.stream().filter(o -> o.direction() == LkjData.LineDirection.DOWN).findFirst().orElseThrow();
        return LkjSurveyImport.append(reviewed(old, docs), up.id(), down.id(), "甲乙交路");
    }

    @Test
    void selectsActualIndependentDirectionsAndAppendsWithoutErasingExistingWork() {
        var docs = papers();
        var first = append(LkjData.Project.empty("工程"), docs);
        assertEquals(2, first.journeys().size()); assertEquals(4, first.routes().size());
        assertTrue(first.routes().stream().allMatch(r -> r.grades().isEmpty()), "surveyed flat geometry is implicit zero grade");
        var journey = first.journeys().getFirst();
        assertEquals(300, first.route(journey.upRouteId()).orElseThrow().length());
        assertEquals(200, first.route(journey.downRouteId()).orElseThrow().length());
        var edited = LkjProjectEdits.edit(first, journey.downRouteId(), LkjProjectEdits.Kind.LIMIT, -1, java.util.Map.ofEntries(java.util.Map.entry("from", "0"), java.util.Map.entry("to", "200"), java.util.Map.entry("kmh", "80")));
        var again = append(edited, docs);
        assertEquals(4, again.journeys().size()); assertEquals(8, again.routes().size());
        assertEquals(edited.routes(), again.routes().subList(0, 4));
        assertEquals(2, again.stations().size());
        assertTrue(docs.stream().flatMap(d -> d.routes().stream()).allMatch(r -> r.adopted != null));
    }

    @Test
    void stationCentreAndDirectionalExitAlignmentAreIndependentAndPassingSignalHasNoStation() throws Exception {
        var p = append(LkjData.Project.empty("工程"), papers());
        var down = p.route(p.journeys().getFirst().downRouteId()).orElseThrow();
        assertEquals(25, down.stations().getFirst().at());
        assertEquals(75, down.stations().getFirst().alignmentAt());
        assertNotNull(down.stations().getFirst().alignmentSignalId());
        assertTrue(down.signals().stream().filter(s -> s.kind() == LkjData.SignalKind.BLOCK).allMatch(s -> s.stationId() == null));
        assertEquals(p, LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(p)));
    }

    @Test
    void unmarkedUpRailDoesNotAcquireTheDownRailStationCentre() {
        var docs = papers();
        docs.getFirst().centres.removeIf(c -> c.point.edge().equals("up"));
        var project = append(LkjData.Project.empty("工程"), docs);
        var journey = project.journeys().getFirst();
        var up = project.route(journey.upRouteId()).orElseThrow();
        var down = project.route(journey.downRouteId()).orElseThrow();
        assertEquals(1, up.stations().size());
        assertEquals(112.5, up.stations().getFirst().at());
        assertEquals(2, down.stations().size());
        assertEquals(25, down.stations().getFirst().at());
    }

    @Test
    void mileageContinuesAcrossPapersAndKeepsIndependentDirection() {
        var p = append(LkjData.Project.empty("工程"), papers());
        var j = p.journeys().getFirst();
        assertEquals(10.15, p.route(j.downRouteId()).orElseThrow().kilometre(150), 1e-9);
        assertEquals(19.8, p.route(j.upRouteId()).orElseThrow().kilometre(200), 1e-9);
    }

    @Test
    void unadoptedOrDisconnectedPaperCannotBecomeAnImplicitShortestChoice() {
        var docs = papers();
        docs.getFirst().routes.forEach(r -> r.adopted = null);
        assertTrue(LkjSurveyImport.options(docs).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> LkjSurveyImport.append(reviewed(LkjData.Project.empty("工程"), docs),
                UUID.randomUUID(), UUID.randomUUID(), "无效"));
    }
    @Test void fractionalLegSumsDoNotProduceCollapsedTerminalMileageRanges() {
        var document=new SurveyDocument();document.id=UUID.randomUUID();var line=UUID.randomUUID();
        document.lines.add(new Line(line,"精度"));var source=new Route(new RouteService(line,false,0));
        var rails=new ArrayList<Rail>();var legs=new ArrayList<Leg>();
        for(int n=0;n<10;n++) {
            rails.add(new Rail("fraction"+n,"p"+n,"p"+(n+1),0,.1,
                    List.of(new Vec3(n/10d,0,0),new Vec3((n+1)/10d,0,0))));
            legs.add(new Leg("fraction"+n,0,.1));
        }
        document.map=new SurveyRails(rails,List.of(),Set.of());source.adopted=new RoutePlan();source.adopted.path=legs;
        var mark=new MileageMark();mark.point=rails.getFirst().point(0);mark.millimetres=12_000_000;source.mileage.add(mark);
        var equal=new MileageMark();equal.point=rails.get(4).point(0);equal.millimetres=12_000_400;source.mileage.add(equal);
        // Both an explicit equal-value recalibration and a genuine jump remain visible.
        var jump=new MileageMark();jump.point=rails.get(8).point(0);jump.millimetres=15_000_000;source.mileage.add(jump);
        document.routes.add(source);
        var route=cn.kycraft.kuayue.driving.survey.LkjImportTestAccess.extract(LkjData.Project.empty("精度"),List.of(document),Set.of(source.id())).routes().getFirst();
        assertEquals(1,route.length());assertEquals(3,route.mileage().size());
        assertEquals(.4,route.mileage().get(1).from(),1e-9);assertEquals(.8,route.mileage().get(2).from(),1e-9);
        assertEquals(route.length(),route.mileage().getLast().to());
        assertTrue(route.mileage().stream().allMatch(m -> m.to()+600>m.from()+600));
        assertEquals(12.0005,route.kilometre(.5),1e-9);assertEquals(15.0001,route.kilometre(.9),1e-9);
    }
    @Test void physicalReversalKeepsItsMileageSignChangeWithoutGeometricSplitRows() {
        var document=new SurveyDocument();document.id=UUID.randomUUID();var line=UUID.randomUUID();
        document.lines.add(new Line(line,"折返"));var source=new Route(new RouteService(line,false,0));
        var rail=new Rail("reversal","a","b",0,10,List.of(new Vec3(0,0,0),new Vec3(10,0,0)));
        document.map=new SurveyRails(List.of(rail),List.of(),Set.of());source.adopted=new RoutePlan();
        source.adopted.path=List.of(new Leg("reversal",0,4),new Leg("reversal",4,10),new Leg("reversal",10,0));
        var mark=new MileageMark();mark.point=rail.point(0);mark.millimetres=10_000_000;source.mileage.add(mark);
        source.mileage.add(SurveyFixtures.mark(rail.point(10), 10_010_000));document.routes.add(source);
        var route=cn.kycraft.kuayue.driving.survey.LkjImportTestAccess.extract(LkjData.Project.empty("折返"),List.of(document),Set.of(source.id())).routes().getFirst();
        assertEquals(2,route.mileage().size());assertEquals(1,route.mileage().getFirst().sign());assertEquals(-1,route.mileage().getLast().sign());
        assertEquals(10.005,route.kilometre(5),1e-9);assertEquals(10.005,route.kilometre(15),1e-9);
    }
    @Test void curveSummaryWeightsArcLengthAndKeepsDirectionAndRealGaps() {
        var samples = new ArrayList<LkjData.Curve>();
        for (int n = 0; n < 9; n++) samples.add(curve(n, n + 1, 100, false));
        samples.add(curve(9, 100, 300, false));
        samples.add(curve(100, 180, 200, true));
        samples.add(curve(180, 200, 400, true));
        samples.add(curve(200.1, 210, 500, true));
        Collections.reverse(samples);
        var saved = List.copyOf(samples);
        var bends = cn.kycraft.kuayue.driving.survey.LkjImportTestAccess.representativeCurves(samples);
        assertEquals(3, bends.size());
        assertEquals(new LkjData.Curve(samples.getLast().id(), 0, 100, 300, false), bends.getFirst());
        assertEquals(200, bends.get(1).radius(), "exactly 80 percent is inclusive");
        assertEquals(100, bends.get(1).from());
        assertEquals(200, bends.get(1).to());
        assertTrue(bends.get(1).right());
        assertEquals(200.1, bends.getLast().from(), "do not fill a real gap");
        assertEquals(saved, samples);
        assertTrue(cn.kycraft.kuayue.driving.survey.LkjImportTestAccess.representativeCurves(List.of()).isEmpty());
    }

    private static LkjData.Curve curve(double from, double to, double radius, boolean right) {
        return new LkjData.Curve(UUID.randomUUID(), from, to, radius, right);
    }

    @Test void sampledBendIsAlreadyOneRecordInSavedGroundProjectInEitherDirection() throws Exception {
        var document = new SurveyDocument();
        document.id = UUID.randomUUID();
        var line = UUID.randomUUID();
        document.lines.add(new Line(line, "曲率采样"));
        var shape = new ArrayList<Vec3>();
        for (int n = 0; n <= 8; n++) {
            double angle = n * Math.PI / 16;
            shape.add(new Vec3(100 * Math.cos(angle), 0, 100 * Math.sin(angle)));
        }
        var rail = new Rail("bend", "a", "b", 0, 50 * Math.PI, List.copyOf(shape));
        document.map = new SurveyRails(List.of(rail), List.of(), Set.of());
        for (boolean reverse : List.of(false, true)) {
            var source = new Route(new RouteService(line, false, 0));
            source.adopted = new RoutePlan();
            source.adopted.path = List.of(new Leg(rail.edge(), reverse ? rail.hi() : 0,
                    reverse ? 0 : rail.hi()));
            document.routes.add(source);
        }
        var imported = cn.kycraft.kuayue.driving.survey.LkjImportTestAccess.extract(LkjData.Project.empty("曲线工程"), List.of(document),
                document.routes.stream().map(Route::id).collect(java.util.stream.Collectors.toSet()));
        var saved = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(imported));
        assertEquals(imported, saved);
        for (var route : saved.routes()) {
            assertEquals(1, route.curves().size(), "the project must not persist local sampling rows");
            assertEquals(100, route.curves().getFirst().radius(), 1e-10);
            assertEquals(rail.hi() / 16, route.curves().getFirst().from(), 1e-10);
            assertEquals(rail.hi() * 15 / 16, route.curves().getFirst().to(), 1e-10);
        }
        assertNotEquals(saved.routes().getFirst().curves().getFirst().right(),
                saved.routes().getLast().curves().getFirst().right());
        assertEquals(shape, document.map.rails.getFirst().shape(), "surveyed geometry remains available");
    }

    @Test void surveyedEqualSlopeSamplesMergeInEachActualTravelDirection() {
        var document=new SurveyDocument();document.id=UUID.randomUUID();var line=UUID.randomUUID();
        document.lines.add(new Line(line,"实测坡道"));
        var rail=new Rail("slope","a","b",0,20,List.of(new Vec3(0,0,0),new Vec3(10,1,0),new Vec3(20,2,0)));
        document.map=new SurveyRails(List.of(rail),List.of(),Set.of());
        for(boolean reverse:List.of(false,true)) {
            var source=new Route(new RouteService(line,false,0));source.adopted=new RoutePlan();
            source.adopted.path=List.of(new Leg("slope",reverse?20:0,reverse?0:20));document.routes.add(source);
        }
        var imported=cn.kycraft.kuayue.driving.survey.LkjImportTestAccess.extract(LkjData.Project.empty("真实坡度"),List.of(document),
                document.routes.stream().map(Route::id).collect(java.util.stream.Collectors.toSet()));
        assertEquals(List.of(new LkjData.Grade(0,20,100)),imported.routes().getFirst().grades());
        assertEquals(List.of(new LkjData.Grade(0,20,-100)),imported.routes().getLast().grades());
    }
}
