package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.*;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

class CarrierBand6502Test {
    private static List<SurveyDocument> corridor(
            RouteService.Direction dir, boolean reversedDraw, int markCount) {
        UUID line = UUID.randomUUID();
        var station = SurveyFixtures.document(line);
        station.station = UUID.randomUUID();
        station.name = "甲";
        var sr = new Rail("main", "a0", "a1", 0, 50, List.of(new Vec3(0, 0, 0), new Vec3(50, 0, 0)));
        var x =
                new Gate(
                        sr.point(0),
                        true,
                        SignalKind.ENTRY,
                        UUID.randomUUID(),
                        "X",
                        SignalConfiguration.Preset.ENTRY.configuration());
        var xf =
                new Gate(
                        sr.point(50),
                        false,
                        SignalKind.ENTRY,
                        UUID.randomUUID(),
                        "XF",
                        SignalConfiguration.Preset.ENTRY.configuration());
        var s =
                new Gate(
                        sr.point(40),
                        true,
                        SignalKind.EXIT,
                        UUID.randomUUID(),
                        "S",
                        SignalConfiguration.Preset.EXIT.configuration());
        var xs =
                new Gate(
                        sr.point(10),
                        false,
                        SignalKind.EXIT,
                        UUID.randomUUID(),
                        "XS",
                        SignalConfiguration.Preset.EXIT.configuration());
        station.map =
                new SurveyRails(
                        List.of(sr),
                        List.of(x, xf, s, xs),
                        List.of(
                                new Insulator(sr.point(20), UUID.randomUUID()),
                                new Insulator(sr.point(30), UUID.randomUUID())),
                        Set.of());
        var r = new Route(new RouteService(line, dir, 0));
        r.adopted = new RoutePlan();
        double from = reversedDraw ? 50 : 0;
        double to = reversedDraw ? 0 : 50;
        r.adopted.start = new Waypoint(sr.point(from));
        r.adopted.end = new Waypoint(sr.point(to));
        r.adopted.path = List.of(new Leg("main", from, to));
        if (markCount >= 1) r.mileage.add(SurveyFixtures.mark(sr.point(5), 10_005_000));
        if (markCount >= 2) r.mileage.add(SurveyFixtures.mark(sr.point(45), 10_045_000));
        if (markCount == 3)
            r.mileage.add(SurveyFixtures.mark(sr.point(25), 10_090_000)); // non-monotonic
        station.routes.add(r);

        var interval = SurveyFixtures.document(line);
        interval.name = "甲乙区间";
        var ir =
                new Rail("main", "a1", "b0", 50, 250, List.of(new Vec3(50, 0, 0), new Vec3(250, 0, 0)));
        interval.map =
                new SurveyRails(
                        List.of(ir),
                        List.of(
                                new Gate(ir.point(50), false, SignalKind.ENTRY, xf.id(), "XF"),
                                new Gate(
                                        ir.point(150),
                                        true,
                                        SignalKind.BLOCK,
                                        UUID.randomUUID(),
                                        "101",
                                        SignalConfiguration.Preset.PASSING.configuration()),
                                new Gate(
                                        ir.point(150),
                                        false,
                                        SignalKind.BLOCK,
                                        UUID.randomUUID(),
                                        "102",
                                        SignalConfiguration.Preset.PASSING.configuration()),
                                new Gate(
                                        ir.point(250),
                                        true,
                                        SignalKind.ENTRY,
                                        UUID.randomUUID(),
                                        "Y",
                                        SignalConfiguration.Preset.ENTRY.configuration())),
                        List.of(new Insulator(ir.point(150), UUID.randomUUID())),
                        Set.of());
        var irRoute = new Route(new RouteService(line, dir, 0));
        irRoute.adopted = new RoutePlan();
        irRoute.adopted.start = new Waypoint(ir.point(reversedDraw ? 250 : 50));
        irRoute.adopted.end = new Waypoint(ir.point(reversedDraw ? 50 : 250));
        irRoute.adopted.path =
                List.of(new Leg("main", reversedDraw ? 250 : 50, reversedDraw ? 50 : 250));
        if (markCount >= 2) {
            irRoute.mileage.add(SurveyFixtures.mark(ir.point(60), 10_060_000));
            irRoute.mileage.add(SurveyFixtures.mark(ir.point(240), 10_240_000));
        }
        interval.routes.add(irRoute);

        return List.of(station, interval);
    }

    private static InterlockingProject project(List<SurveyDocument> docs) {
        var edits = new InterlockingProject.Edits();
        edits.station.managedAreas.add(docs.getFirst().id());
        edits.station.managedAreas.add(docs.get(1).id());
        return new InterlockingProject(docs, edits);
    }

    private static StationDesign.End endByNumber(InterlockingProject p, String number) {
        return p.station.ends.values().stream()
                .filter(e -> number.equals(p.plan.signals.get(e.gate()).number()))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void doubleTrackDownAndUpFixCarrierBandToPhysicalMainlineIncludingReverseRunning() {
        for (var dir : List.of(RouteService.Direction.DOWN, RouteService.Direction.UP)) {
            String band = dir.title;
            var p = project(corridor(dir, dir == RouteService.Direction.UP, 2));
            for (String number : List.of("X", "XF")) {
                var end = endByNumber(p, number);
                assertEquals(StationDesign.LineLayout.DOUBLE, end.layout(), number);
                assertEquals(band, end.departingBand(), number);
                assertEquals(band, end.receivingBand(), number);
            }
            var blockWays =
                    p.plan.ways.values().stream().filter(w -> w.block()).toList();
            assertFalse(blockWays.isEmpty());
            for (var w : blockWays) assertEquals(band, p.station.blockBand(w), w.id());
        }
    }

    @Test
    void singleTrackBothUsesMileageDirectionPerTravelHeadingEvenWhenDrawnReversed() {
        var p = project(corridor(RouteService.Direction.BOTH, true, 2));
        var issues = Station6502.signalProblems(p);
        assertTrue(
                issues.stream()
                        .noneMatch(
                                s ->
                                        s.contains(RouteMileage.MISSING_BOTH_BAND_MARKS)
                                                || s.contains(RouteMileage.CONFLICT_NON_MONOTONIC)),
                issues::toString);

        var x = endByNumber(p, "X");
        assertEquals(StationDesign.LineLayout.SINGLE, x.layout());
        assertEquals(StationDesign.Use.BOTH, x.use());
        assertEquals("下行", x.receivingBand());
        assertEquals("上行", x.departingBand());

        var xf = endByNumber(p, "XF");
        assertEquals(StationDesign.LineLayout.SINGLE, xf.layout());
        assertEquals(StationDesign.Use.BOTH, xf.use());
        assertEquals("上行", xf.receivingBand());
        assertEquals("下行", xf.departingBand());

        var bands = new HashSet<String>();
        for (var w : p.plan.ways.values())
            if (w.block()) bands.add(p.station.blockBand(w));
        assertEquals(Set.of("下行", "上行"), bands);
    }

    @Test
    void singleTrackBothWithoutTwoMarksOrWithConflictReportsDiagnosticAndLeavesBandEmpty() {
        var missing = project(corridor(RouteService.Direction.BOTH, false, 1));
        var xMissing = endByNumber(missing, "X");
        assertEquals(StationDesign.LineLayout.SINGLE, xMissing.layout());
        assertEquals("", xMissing.receivingBand());
        assertEquals("", xMissing.departingBand());
        var missingProblems = Station6502.signalProblems(missing);
        assertTrue(
                missingProblems.stream()
                        .anyMatch(
                                s ->
                                        s.contains(RouteMileage.MISSING_BOTH_BAND_MARKS)
                                                || s.contains(RouteMileage.MISSING_BOTH_MARKS)),
                missingProblems::toString);

        var conflict = project(corridor(RouteService.Direction.BOTH, false, 3));
        var xConflict = endByNumber(conflict, "X");
        assertEquals("", xConflict.receivingBand());
        var conflictProblems = Station6502.signalProblems(conflict);
        assertTrue(
                conflictProblems.stream()
                        .anyMatch(s -> s.contains(RouteMileage.CONFLICT_NON_MONOTONIC)),
                conflictProblems::toString);
    }
}
