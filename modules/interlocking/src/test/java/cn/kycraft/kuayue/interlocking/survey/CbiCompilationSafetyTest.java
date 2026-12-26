package cn.kycraft.kuayue.interlocking.survey;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable;
import cn.kycraft.kuayue.interlocking.cbi.CbiPlan;
import cn.kycraft.kuayue.interlocking.cbi.CbiPlanCodec;
import cn.kycraft.kuayue.interlocking.cbi.CbiRuntimeEngine;
import cn.kycraft.kuayue.interlocking.design.LogicGraph;
import cn.kycraft.kuayue.interlocking.design.DesignFiles;
import cn.kycraft.kuayue.interlocking.design.DesignOperations;
import cn.kycraft.kuayue.interlocking.design.HistoricalDesignFixture;
import cn.kycraft.kuayue.interlocking.design.InterlockingProject;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.Role;
import cn.kycraft.kuayue.interlocking.design.StationDesign;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.MeasuredFork;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;

/** Regression coverage for survey and station-design requirements compiled into a CBI table. */
class CbiCompilationSafetyTest {
    private static SurveyDocument sheet(String fixture) throws Exception {
        var path = Path.of("src/test/resources/fixtures/qinghe/" + fixture + ".nbt");
        var sheet = HistoricalDesignFixture.read(NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap()))
                .sheets.getFirst();
        HistoricalSurveyFixture.wireEntries(sheet);
        return sheet;
    }

    private static InterlockingProject qinghe(String fixture) throws Exception {
        SurveyDocument sheet = sheet(fixture);
        var project = new InterlockingProject(List.of(sheet), new InterlockingProject.Edits());
        boolean branch = sheet.map.gates.stream().anyMatch(g -> "D3".equals(g.number()));
        for (var end : project.station.ends.values()) {
            boolean semi = branch && "SF".equals(project.plan.signals.get(end.gate()).number());
            project.station.configure(end.gate(), new StationDesign.Profile(
                    semi ? StationDesign.LineLayout.SINGLE : StationDesign.LineLayout.DOUBLE,
                    semi || end.use() == StationDesign.Use.UNKNOWN
                            ? StationDesign.Use.BOTH : end.use(),
                    semi ? StationDesign.BlockEquipment.D64 : StationDesign.BlockEquipment.AUTO_FOUR,
                    semi ? StationDesign.Detection.NONE : StationDesign.Detection.TRACK_CIRCUIT,
                    semi ? StationDesign.BlockMode.SEMI_AUTOMATIC : StationDesign.BlockMode.AUTOMATIC,
                    true, false));
        }
        project.rebuild();
        return project;
    }

    private static CbiInterlockingTable.RouteEntry route(CbiPlan plan, String start, String end) {
        return plan.table().routes().values().stream()
                .filter(r -> r.name().contains(start + " → " + end))
                .findFirst().orElseThrow();
    }

    private static InterlockingProject corridorStation(SurveyDocument sheet) {
        var project = new InterlockingProject(List.of(sheet), new InterlockingProject.Edits());
        for (var end : project.station.ends.values()) {
            project.station.configure(end.gate(), new StationDesign.Profile(
                    StationDesign.LineLayout.SINGLE, StationDesign.Use.BOTH,
                    StationDesign.BlockEquipment.D64, StationDesign.Detection.NONE,
                    StationDesign.BlockMode.SEMI_AUTOMATIC, true, false));
        }
        project.rebuild();
        return project;
    }

    @Test
    void routeDirectionUsesMeasuredMainlineAndStaysUnknownWithoutMileageEvidence() {
        var measured = CorridorFixtures.corridorSheets(false, 0).getFirst();
        var project = corridorStation(measured);
        var plan = CbiPlan.compile(project, "甲站");
        var justified = plan.table().routes().values().stream()
                .filter(r -> !r.direction().isEmpty()).toList();
        assertFalse(justified.isEmpty(), "surveyed station mainline should provide a direction");
        for (var route : justified) {
            var way = project.plan.ways.get(route.id());
            var end = project.station.ends.get(
                    project.station.ends.containsKey(way.from()) ? way.from() : way.to());
            assertNotNull(end);
            assertEquals(end.gate().equals(way.from())
                    ? end.receivingBand() : end.departingBand(), route.direction());
            assertEquals(route.direction(), CbiPlanCodec.decodeBytes(CbiPlanCodec.encodeBytes(plan))
                    .table().route(route.id()).orElseThrow().direction());
        }

        var unmeasured = CorridorFixtures.corridorSheets(false, 0).getFirst();
        unmeasured.routes.forEach(r -> r.mileage.clear());
        var unknownPlan = CbiPlan.compile(corridorStation(unmeasured), "甲站");
        assertFalse(unknownPlan.table().routes().isEmpty());
        assertTrue(unknownPlan.table().routes().values().stream()
                .allMatch(r -> r.direction().isEmpty()));
    }

    @Test
    void clearedRouteListSurvivesDesignAndPlanRoundTrips() throws Exception {
        var project = qinghe("清河列车进路");
        assertFalse(project.enabledRoutes.isEmpty());
        for (String id : List.copyOf(project.enabledRoutes)) project.station.delete(id);
        var restored = new InterlockingProject(project.sheets,
                DesignFiles.decodeEdits(DesignFiles.edits(project.edits)));
        assertTrue(restored.enabledRoutes.isEmpty());
        var plan = CbiPlan.compile(restored, "清河空表");
        assertTrue(plan.table().routes().isEmpty());
        assertTrue(CbiPlanCodec.decodeBytes(CbiPlanCodec.encodeBytes(plan)).table().routes().isEmpty());
    }

    @Test
    void currentDirectionAndApproachAreCompiledFromSurvey() throws Exception {
        var project = qinghe("清河列车进路");
        var plan = CbiPlan.compile(project, "清河");
        var departure = route(plan, "XII", "S");
        assertTrue(departure.approachSections().stream()
                .anyMatch(s -> "5G".equals(project.name(s))), departure::toString);
        assertEquals(departure.approachSections(), CbiPlanCodec.decodeBytes(
                CbiPlanCodec.encodeBytes(plan)).table().route(departure.id()).orElseThrow().approachSections());

        String gate = departure.actualEndSignalId();
        project.station.configure(gate, new StationDesign.Profile(
                StationDesign.LineLayout.DOUBLE, StationDesign.Use.IN,
                StationDesign.BlockEquipment.AUTO_FOUR, StationDesign.Detection.TRACK_CIRCUIT,
                StationDesign.BlockMode.AUTOMATIC, false, false));
        project.rebuild();
        assertFalse(project.station.allowed(project.plan.ways.get(departure.id())));
        assertThrows(IllegalArgumentException.class, () -> CbiPlan.compile(project, "清河"));
    }

    @Test
    void pointRequirementsAgreeWithDesignAndIncludeDoubleDriveMembers() throws Exception {
        var project = qinghe("清河列车进路");
        var initial = CbiPlan.compile(project, "清河");
        var candidate = route(initial, "XII", "S");
        String guard = project.plan.arms.keySet().stream()
                .filter(id -> !candidate.allRequiredPoints().containsKey(id))
                .filter(id -> !project.edits.paired.containsKey(id))
                .findFirst().orElseThrow();
        for (boolean reverse : List.of(false, true)) {
            DesignOperations.routePoints(project, candidate.id(), guard,
                    DesignOperations.RoutePoints.GUARDS, reverse);
            project.rebuild();
            var plan = CbiPlan.compile(project, "清河");
            var compiled = plan.table().route(candidate.id()).orElseThrow();
            assertEquals(!reverse, compiled.flankPoints().get(guard));
            for (var r : plan.table().routes().values()) {
                var expected = project.station.openingPoints(project.plan.ways.get(r.designRouteId()),
                        project.station.data.routes.get(r.designRouteId()));
                expected.forEach((id, designReverse) ->
                        assertEquals(!designReverse, r.allRequiredPoints().get(id),
                                () -> r.name() + " / " + project.name(id)));
            }
            assertTrue(plan.table().points().values().stream()
                    .anyMatch(p -> !p.protectedSections().isEmpty()));
            var decoded = CbiPlanCodec.decodeBytes(CbiPlanCodec.encodeBytes(plan));
            assertEquals(plan.table().points(), decoded.table().points());
        }
    }

    @Test
    void shuntingNatureFollowsDestinationRatherThanStartSignalKind() throws Exception {
        var project = qinghe("清河调车与二方向");
        var route = route(CbiPlan.compile(project, "清河"), "SII", "D3");
        assertEquals(SignalKind.EXIT, project.plan.signals.get(route.startPort().signalId()).kind());
        assertFalse(route.trainRoute());
        assertEquals(Role.DA, route.startPort().role());
        assertEquals(Role.DA, route.terminalPort().role());
        assertEquals("B", route.targetAspect());
        assertTrue(route.trackCode().isEmpty());
    }

    @Test
    void missingMeasuredMotorInvalidatesAffectedPlan() throws Exception {
        SurveyDocument sheet = sheet("清河列车进路");
        var original = qinghe("清河列车进路");
        var site = original.station.flanks.forks.entrySet().stream()
                .filter(e -> !original.edits.paired.containsKey(e.getKey()))
                .findFirst().orElseThrow().getValue();
        var map = sheet.map;
        var toe = map.rails.stream().filter(r -> r.edge().equals(site.toe().rail())
                && (r.xyz(r.lo()).distanceToSqr(site.toe().at()) < 1e-6
                || r.xyz(r.hi()).distanceToSqr(site.toe().at()) < 1e-6))
                .findFirst().orElseThrow();
        String key = toe.xyz(toe.lo()).distanceToSqr(site.toe().at()) < 1e-6 ? toe.a() : toe.b();
        var forks = new LinkedHashMap<>(map.forks);
        forks.put(key, new MeasuredFork(key, List.of(site.normal().rail(), site.reverse().rail()), 0, 0));
        sheet.map = new SurveyRails(map.rails, map.gates, map.insulators, map.turns,
                forks, map.divisions, map.axleCounters);
        var project = new InterlockingProject(List.of(sheet), original.edits.copy());
        assertFalse(project.plan.incompleteWays.isEmpty());
        assertThrows(IllegalArgumentException.class, () -> CbiPlan.compile(project, "缺机清河"));
    }

    @Test
    void orderedLampRulesSurviveDesignAndCbiExportWithoutChangingTheTrackCode() throws Exception {
        var project = qinghe("清河列车进路");
        var route = route(CbiPlan.compile(project, "清河"), "X", "S3");
        String id = route.startPort().signalId();
        var graph = new LogicGraph();
        var yes = graph.add(LogicGraph.Op.TRUE, "", "", 0, 0);
        var out = graph.add(LogicGraph.Op.LAMP, id, "output", 160, 0);
        out.rule("", "U1+U2", yes.id);
        out.rule("", "L", yes.id);
        out.moveRow(1, 0);
        project.edits.graphs.put(new InterlockingProject.Page(id, "output").id(), graph);
        var reloaded = DesignFiles.decode(DesignFiles.encode(project));
        var plan = CbiPlanCodec.decodeBytes(CbiPlanCodec.encodeBytes(CbiPlan.compile(reloaded, "清河")));
        assertNotNull(plan.hooks().forDevice(id).aspectOverride());
        var engine = new CbiRuntimeEngine(plan);
        engine.setAllSectionsClear();
        engine.setAllPointsNormal();
        engine.setAllSignalsRedProved();
        assertTrue(engine.requestRoute(route.id()).accepted());
        for (int i = 0; i < 10; i++) {
            engine.tick();
            engine.applyIdealFieldEcho();
        }
        assertEquals("L", engine.signalAspectCommand(id), engine.lastReason());
        assertEquals("UU", engine.trackCode(route.sections().getFirst()));
    }

    @Test
    void independentCodeReceiverUsesOnlyTheSurveyedBandAndActualInputs() throws Exception {
        var project = corridorStation(CorridorFixtures.corridorSheets(false, 0).getFirst());
        var table = CbiPlan.compile(project, "甲站").table();
        var route = table.routes().values().stream()
                .filter(r -> r.trainRoute() && !r.direction().isEmpty() && !r.sections().isEmpty()
                        && r.isDeparture(table.devices()))
                .findFirst().orElseThrow();
        String section = route.sections().getFirst();
        var graph = new LogicGraph();
        var clear = graph.add(LogicGraph.Op.READ, section, "空闲", 0, 0);
        var yes = graph.add(LogicGraph.Op.TRUE, "", "", 0, 40);
        var out = graph.add(LogicGraph.Op.CODE, section, "output", 160, 0);
        out.rule("上行".equals(route.direction()) ? "下行" : "上行", "L", yes.id);
        out.rule(route.direction(), "HU", clear.id);
        out.rule(route.direction(), "无码", yes.id);
        project.edits.graphs.put(new InterlockingProject.Page(section, "output").id(), graph);
        var plan = CbiPlanCodec.decodeBytes(CbiPlanCodec.encodeBytes(CbiPlan.compile(project, "甲站")));
        assertNotNull(plan.hooks().forDevice(section).trackCode());
        var engine = new CbiRuntimeEngine(plan);
        engine.setAllSectionsClear();
        engine.setAllPointsNormal();
        engine.setAllSignalsRedProved();
        assertTrue(engine.requestRoute(route.id()).accepted());
        for (int i = 0; i < 10; i++) {
            engine.tick();
            engine.applyIdealFieldEcho();
        }
        // A wired output does not bypass 64D departure permission.
        assertTrue(engine.trackCodes(section).isEmpty());
        var gate = engine.blockGate(route.blockGateId()).orElseThrow();
        gate.ktxz = LogicGraph.Value.ON;
        gate.fsbjFb = LogicGraph.Value.ON;
        gate.ktj = gate.permit = LogicGraph.Value.ON;
        gate.xzj = LogicGraph.Value.OFF;
        for (int i = 0; i < 5; i++) {
            engine.tick();
            engine.applyIdealFieldEcho();
        }
        assertEquals(Map.of(route.direction(), "HU"), engine.trackCodes(section), engine.lastReason());
        engine.setSectionOccupied(section, true);
        engine.tick();
        assertTrue(engine.trackCodes(section).isEmpty());
    }

    @Test
    void guideKeepsTheSameSurveyedPathAcrossExportAndNeverCarriesACabCode() throws Exception {
        var p = qinghe("清河调车与二方向");
        var plan = CbiPlan.compile(p, "清河");
        var table = CbiPlanCodec.decodeBytes(CbiPlanCodec.encodeBytes(plan)).table();
        var guides = table.routes().values().stream().filter(CbiInterlockingTable.RouteEntry::guiding).toList();
        assertEquals(6, guides.size());
        for (var guide : guides) {
            var regular = table.route(guide.designRouteId()).orElseThrow();
            assertEquals(regular.sections(), guide.sections());
            assertEquals(regular.allRequiredPoints(), guide.allRequiredPoints());
            assertEquals(regular.terminalPort(), guide.terminalPort());
            assertEquals(regular.viaButtons(), guide.viaButtons());
            assertTrue(guide.trackCode().isEmpty());
        }
    }

    @Test
    void exportedClearanceUsesTheActualArmAndSkipsRouteGuiding() throws Exception {
        var source = Station6502Test.qingheWithJoint("9_15", 8);
        var plan = CbiPlanCodec.decodeBytes(CbiPlanCodec.encodeBytes(CbiPlan.compile(source, "清河")));
        var crossing = route(plan, "X", "SII");
        assertEquals(2, crossing.flankPoints().size());
        assertTrue(crossing.flankPoints().values().stream().allMatch(Boolean.TRUE::equals));
        assertEquals(1, crossing.clearance().size());
        var proof = crossing.clearance().getFirst();
        assertTrue(crossing.flankPoints().containsKey(proof.isolator()));
        assertFalse(proof.isolateNormal());
        assertFalse(crossing.sections().contains(proof.track()));
        assertTrue(plan.table().route("YA/" + crossing.id()).orElseThrow().clearance().isEmpty());
        var direct = source.plan.ways.values().stream()
                .filter(w -> w.from().equals(crossing.startPort().signalId())
                        && source.plan.signals.get(source.plan.terminal(w)).number().equals("SI"))
                .findFirst().orElseThrow();
        assertTrue(plan.table().route(direct.id()).orElseThrow().clearance().isEmpty());
    }
}
