package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

class SingleTrackBothImportTest {
    private static List<SurveyDocument> singleTrackCorridor(boolean withMarks) {
        UUID line = UUID.randomUUID();
        var a = SurveyFixtures.document(line);
        a.station = UUID.randomUUID();
        a.name = "甲";
        var ra = new Rail("main", "a0", "a1", 0, 50, List.of(new Vec3(0, 0, 0), new Vec3(50, 0, 0)));
        a.map =
                new SurveyRails(
                        List.of(ra),
                        List.of(
                                new Gate(ra.point(0), true, SignalKind.ENTRY, UUID.randomUUID(), "X"),
                                new Gate(ra.point(50), false, SignalKind.ENTRY, UUID.randomUUID(), "XF"),
                                new Gate(ra.point(40), true, SignalKind.EXIT, UUID.randomUUID(), "S1"),
                                new Gate(ra.point(10), false, SignalKind.EXIT, UUID.randomUUID(), "XS1")),
                        Set.of());
        var routeA = new Route(new RouteService(line, RouteService.Direction.BOTH, 0));
        routeA.adopted = new RoutePlan();
        // Drawn in reverse endpoint order (50 -> 0) to prove auto-orientation also runs.
        routeA.adopted.path = List.of(new Leg("main", 50, 0));
        routeA.adopted.start = new Waypoint(ra.point(50));
        routeA.adopted.end = new Waypoint(ra.point(0));
        routeA.centres.add(new Located(ra.point(25)));
        if (withMarks) {
            routeA.mileage.add(SurveyFixtures.mark(ra.point(0), 10_000_000));
            routeA.mileage.add(SurveyFixtures.mark(ra.point(50), 10_050_000));
        }
        a.routes.add(routeA);

        var interval = SurveyFixtures.document(line);
        interval.name = "甲乙区间";
        var ri =
                new Rail(
                        "main", "a1", "b0", 50, 250, List.of(new Vec3(50, 0, 0), new Vec3(250, 0, 0)));
        interval.map =
                new SurveyRails(
                        List.of(ri),
                        List.of(
                                new Gate(ri.point(50), false, SignalKind.ENTRY, UUID.randomUUID(), "XF"),
                                new Gate(ri.point(250), true, SignalKind.ENTRY, UUID.randomUUID(), "Y"),
                                new Gate(ri.point(150), true, SignalKind.BLOCK, UUID.randomUUID(), "T1")),
                        Set.of());

        var b = SurveyFixtures.document(line);
        b.station = UUID.randomUUID();
        b.name = "乙";
        var rb =
                new Rail(
                        "main", "b0", "b1", 250, 300, List.of(new Vec3(250, 0, 0), new Vec3(300, 0, 0)));
        b.map =
                new SurveyRails(
                        List.of(rb),
                        List.of(
                                new Gate(rb.point(250), true, SignalKind.ENTRY, UUID.randomUUID(), "Y"),
                                new Gate(rb.point(300), false, SignalKind.ENTRY, UUID.randomUUID(), "YF"),
                                new Gate(rb.point(290), true, SignalKind.EXIT, UUID.randomUUID(), "S2"),
                                new Gate(rb.point(260), false, SignalKind.EXIT, UUID.randomUUID(), "XS2")),
                        Set.of());
        var routeB = new Route(new RouteService(line, RouteService.Direction.BOTH, 0));
        routeB.adopted = new RoutePlan();
        // No local marks on B; relies on cross-sheet propagation from A through the interval.
        routeB.adopted.path = List.of(new Leg("main", 300, 250));
        routeB.adopted.start = new Waypoint(rb.point(300));
        routeB.adopted.end = new Waypoint(rb.point(250));
        routeB.centres.add(new Located(rb.point(275)));
        b.routes.add(routeB);

        return List.of(a, interval, b);
    }

    @Test
    void singleTrackBothSurveyedOnceImportsBothDownAndUpJourneys() {
        var docs = singleTrackCorridor(true);
        var before = docs.stream().map(SurveyDocument::copy).toList();
        var options = LkjSurveyImport.options(docs);
        var downOption =
                options.stream()
                        .filter(o -> o.direction() == LkjData.LineDirection.DOWN)
                        .findFirst()
                        .orElseThrow();
        var upOption =
                options.stream()
                        .filter(o -> o.direction() == LkjData.LineDirection.UP)
                        .findFirst()
                        .orElseThrow();
        var project =
                LkjSurveyImport.append(
                        LkjSurveyImportTest.reviewed(LkjData.Project.empty("单线工程"), docs),
                        upOption.id(), downOption.id(), "甲乙单线");
        assertEquals(before, docs);
        assertEquals(1, project.journeys().size());
        var journey = project.journeys().getFirst();
        var down = project.route(journey.downRouteId()).orElseThrow();
        var up = project.route(journey.upRouteId()).orElseThrow();
        assertEquals(300, down.length(), 1e-6);
        assertEquals(300, up.length(), 1e-6);
        assertEquals(10.0, down.kilometre(0), 1e-9);
        assertEquals(10.3, down.kilometre(300), 1e-9);
        assertEquals(10.3, up.kilometre(0), 1e-9);
        assertEquals(10.0, up.kilometre(300), 1e-9);

        var areaA = SurveySnapshots.area(docs.getFirst());
        assertEquals(2, areaA.routes().size());
        UUID origId = docs.getFirst().routes.getFirst().id;
        assertTrue(
                areaA.routes().stream()
                        .anyMatch(r -> r.id().equals(RouteMileage.derivedId(origId, RouteService.Direction.DOWN))));
        assertTrue(
                areaA.routes().stream()
                        .anyMatch(r -> r.id().equals(RouteMileage.derivedId(origId, RouteService.Direction.UP))));
    }

    @Test
    void unorientedSingleTrackBothDoesNotGuessDownOrUpOptions() {
        var docs = singleTrackCorridor(false);
        assertTrue(LkjSurveyImport.options(docs).isEmpty());
        assertTrue(SurveySnapshots.area(docs.getFirst()).routes().isEmpty());
    }
}
