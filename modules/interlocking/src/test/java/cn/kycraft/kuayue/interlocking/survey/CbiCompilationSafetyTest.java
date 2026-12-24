package cn.kycraft.kuayue.interlocking.survey;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable;
import cn.kycraft.kuayue.interlocking.cbi.CbiPlan;
import cn.kycraft.kuayue.interlocking.cbi.CbiPlanCodec;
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
                var expected = project.station.required(project.plan.ways.get(r.id()));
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
}
