package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.RouteService.Direction.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

class AuditSurveyFixesTest {
    private static Rail rail(String edge, String a, String b, double lo, double hi) {
        return new Rail(edge, a, b, lo, hi, List.of(new Vec3(lo, 0, 0), new Vec3(hi, 0, 0)));
    }

    private static List<SurveyDocument> singleTrackCorridor(
            UUID line, boolean withStationMarks, boolean withManualInterval) {
        var a = SurveyFixtures.document(line);
        a.station = UUID.randomUUID();
        a.name = "甲";
        var ra = rail("main", "a0", "a1", 0, 50);
        a.map =
                new SurveyRails(
                        List.of(ra),
                        List.of(
                                new Gate(ra.point(0), true, SignalKind.ENTRY, UUID.randomUUID(), "X"),
                                new Gate(ra.point(50), false, SignalKind.ENTRY, UUID.randomUUID(), "XF")),
                        Set.of());
        var routeA = new Route(new RouteService(line, BOTH, 0));
        routeA.adopted = new RoutePlan();
        routeA.adopted.path = List.of(new Leg("main", 50, 0));
        routeA.adopted.start = new Waypoint(ra.point(50));
        routeA.adopted.end = new Waypoint(ra.point(0));
        routeA.centres.add(new Located(ra.point(25)));
        if (withStationMarks) {
            routeA.mileage.add(SurveyFixtures.mark(ra.point(0), 10_000_000));
            routeA.mileage.add(SurveyFixtures.mark(ra.point(50), 10_050_000));
        }
        a.routes.add(routeA);

        var interval = SurveyFixtures.document(line);
        interval.name = "甲乙区间";
        var ri = rail("main", "a1", "b0", 50, 250);
        interval.map =
                new SurveyRails(
                        List.of(ri),
                        List.of(
                                new Gate(ri.point(50), false, SignalKind.ENTRY, UUID.randomUUID(), "XF"),
                                new Gate(ri.point(250), true, SignalKind.ENTRY, UUID.randomUUID(), "Y")),
                        Set.of());
        if (withManualInterval) {
            var routeI = new Route(new RouteService(line, BOTH, 0));
            routeI.adopted = new RoutePlan();
            routeI.adopted.start = new Waypoint(ri.point(50));
            routeI.adopted.end = new Waypoint(ri.point(250));
            routeI.adopted.path = List.of(new Leg("main", 50, 250));
            interval.routes.add(routeI);
        }

        var b = SurveyFixtures.document(line);
        b.station = UUID.randomUUID();
        b.name = "乙";
        var rb = rail("main", "b0", "b1", 250, 300);
        b.map =
                new SurveyRails(
                        List.of(rb),
                        List.of(
                                new Gate(rb.point(250), true, SignalKind.ENTRY, UUID.randomUUID(), "Y"),
                                new Gate(rb.point(300), false, SignalKind.ENTRY, UUID.randomUUID(), "YF")),
                        Set.of());
        var routeB = new Route(new RouteService(line, BOTH, 0));
        routeB.adopted = new RoutePlan();
        routeB.adopted.path = List.of(new Leg("main", 300, 250));
        routeB.adopted.start = new Waypoint(rb.point(300));
        routeB.adopted.end = new Waypoint(rb.point(250));
        routeB.centres.add(new Located(rb.point(275)));
        b.routes.add(routeB);

        return List.of(a, interval, b);
    }

    private static List<SurveyDocument> parallelNormalCorridor(UUID otherLine, double zOffset) {
        var a = SurveyFixtures.document(otherLine);
        a.station = UUID.randomUUID();
        a.name = "丙";
        var ra =
                new Rail(
                        "other_main",
                        "c0",
                        "c1",
                        0,
                        50,
                        List.of(new Vec3(0, 0, zOffset), new Vec3(50, 0, zOffset)));
        a.map =
                new SurveyRails(
                        List.of(ra),
                        List.of(
                                new Gate(ra.point(0), true, SignalKind.ENTRY, UUID.randomUUID(), "P"),
                                new Gate(ra.point(50), false, SignalKind.ENTRY, UUID.randomUUID(), "PF")),
                        Set.of());
        var routeA = new Route(new RouteService(otherLine, DOWN, 0));
        routeA.adopted = new RoutePlan();
        routeA.adopted.start = new Waypoint(ra.point(0));
        routeA.adopted.end = new Waypoint(ra.point(50));
        routeA.adopted.path = List.of(new Leg("other_main", 0, 50));
        routeA.centres.add(new Located(ra.point(25)));
        a.routes.add(routeA);

        var interval = SurveyFixtures.document(otherLine);
        interval.name = "丙丁区间";
        var ri =
                new Rail(
                        "other_main",
                        "c1",
                        "d0",
                        50,
                        150,
                        List.of(new Vec3(50, 0, zOffset), new Vec3(150, 0, zOffset)));
        interval.map =
                new SurveyRails(
                        List.of(ri),
                        List.of(
                                new Gate(ri.point(50), false, SignalKind.ENTRY, UUID.randomUUID(), "PF"),
                                new Gate(ri.point(150), true, SignalKind.ENTRY, UUID.randomUUID(), "Q")),
                        Set.of());

        var b = SurveyFixtures.document(otherLine);
        b.station = UUID.randomUUID();
        b.name = "丁";
        var rb =
                new Rail(
                        "other_main",
                        "d0",
                        "d1",
                        150,
                        200,
                        List.of(new Vec3(150, 0, zOffset), new Vec3(200, 0, zOffset)));
        b.map =
                new SurveyRails(
                        List.of(rb),
                        List.of(
                                new Gate(rb.point(150), true, SignalKind.ENTRY, UUID.randomUUID(), "Q"),
                                new Gate(rb.point(200), false, SignalKind.ENTRY, UUID.randomUUID(), "QF")),
                        Set.of());
        var routeB = new Route(new RouteService(otherLine, DOWN, 0));
        routeB.adopted = new RoutePlan();
        routeB.adopted.start = new Waypoint(rb.point(150));
        routeB.adopted.end = new Waypoint(rb.point(200));
        routeB.adopted.path = List.of(new Leg("other_main", 150, 200));
        routeB.centres.add(new Located(rb.point(175)));
        b.routes.add(routeB);

        return List.of(a, interval, b);
    }

    @Test
    void conflictingManualBothRouteBlocksAutoInferenceWithoutBlockingOtherLines() {
        UUID badLine = UUID.randomUUID();
        var docs = new ArrayList<>(singleTrackCorridor(badLine, true, true));
        var iv = docs.get(1);
        var ri = iv.map.rails.getFirst();
        var badRoute = iv.routes.getFirst();
        badRoute.mileage.addAll(
                List.of(
                        SurveyFixtures.mark(ri.point(60), 10_110_000),
                        SurveyFixtures.mark(ri.point(120), 10_999_000),
                        SurveyFixtures.mark(ri.point(180), 10_230_000)));
        assertTrue(RouteMileage.orientAll(docs).result(iv.id, badRoute.id).conflict());

        UUID goodLine = UUID.randomUUID();
        docs.addAll(parallelNormalCorridor(goodLine, 20));
        // Also let the normal line share the exact same interval sheet without conflicting.
        var normalStationA = docs.get(3);
        var normalIv = docs.get(4);
        var normalStationB = docs.get(5);
        iv.lines.addAll(normalStationA.lines);
        normalStationA.lines.add(docs.getFirst().lines.getFirst());
        normalStationB.lines.add(docs.getFirst().lines.getFirst());
        var sharedRails = new ArrayList<>(iv.map.rails);
        sharedRails.addAll(normalIv.map.rails);
        var sharedGates = new ArrayList<>(iv.map.gates);
        sharedGates.addAll(normalIv.map.gates);
        iv.map = new SurveyRails(sharedRails, sharedGates, Set.of());
        docs.remove(4);

        var parts = SavedIntervalRoutes.parts(docs);
        assertTrue(
                parts.stream()
                        .noneMatch(
                                p ->
                                        p.document().stationId() == null
                                                && p.source().service().line().equals(badLine)),
                "conflicting manual BOTH route must not be bypassed by auto-inference");
        assertTrue(
                parts.stream()
                        .anyMatch(
                                p ->
                                        p.document().stationId() == null
                                                && p.source().service().line().equals(goodLine)),
                "unrelated normal line must still resolve");
    }

    @Test
    void unorientedManualBothAndConflictingAnnotationBlockAutoInference() {
        UUID line = UUID.randomUUID();
        // Case 1: unoriented manual BOTH route on an interval with directed DOWN stations.
        var unorientedDocs = singleTrackCorridor(line, false, true);
        var a = unorientedDocs.get(0);
        var b = unorientedDocs.get(2);
        a.routes.getFirst().service = new RouteService(line, DOWN, 0);
        a.routes.getFirst().adopted.start = new Waypoint(a.map.rails.getFirst().point(0));
        a.routes.getFirst().adopted.end = new Waypoint(a.map.rails.getFirst().point(50));
        a.routes.getFirst().adopted.path = List.of(new Leg("main", 0, 50));
        b.routes.getFirst().service = new RouteService(line, DOWN, 0);
        b.routes.getFirst().adopted.start = new Waypoint(b.map.rails.getFirst().point(250));
        b.routes.getFirst().adopted.end = new Waypoint(b.map.rails.getFirst().point(300));
        b.routes.getFirst().adopted.path = List.of(new Leg("main", 250, 300));
        assertTrue(
                SavedIntervalRoutes.parts(unorientedDocs).stream()
                        .noneMatch(p -> p.document().stationId() == null),
                "unoriented manual BOTH route must block auto-inference fallback");

        // Case 2: conflicting annotation-only BOTH route (non-monotonic and duplicate km).
        for (long[] kms : new long[][] {{10_110_000, 10_999_000, 10_230_000}, {10_110_000, 10_110_000}}) {
            var docs = singleTrackCorridor(line, true, false);
            var iv = docs.get(1);
            var ri = iv.map.rails.getFirst();
            var sheet = new StationSheet(iv);
            sheet.restoreChoice(docs.getFirst().routes.getFirst().service);
            sheet.selectVisitAt(ri.point(150));
            var ann = sheet.visit(true);
            for (int i = 0; i < kms.length; i++)
                ann.mileage.add(SurveyFixtures.mark(ri.point(60 + i * 60), kms[i]));
            iv.routes.add(ann);
            assertTrue(RouteMileage.orientAll(docs).result(iv.id, ann.id).conflict());
            assertTrue(
                    SavedIntervalRoutes.parts(docs).stream()
                            .noneMatch(p -> p.document().stationId() == null),
                    "conflicting annotation must block auto-inference fallback");
        }
    }

    @Test
    void singleMarkOnAutoIntervalIsPreservedForBothDownAndUp() {
        for (int mode = 0; mode < 3; mode++) {
            UUID line = UUID.randomUUID();
            var docs = singleTrackCorridor(line, true, false);
            var iv = docs.get(1);
            var ri = iv.map.rails.getFirst();
            var sheet = new StationSheet(iv);
            sheet.restoreChoice(docs.getFirst().routes.getFirst().service);
            sheet.selectVisitAt(ri.point(150));
            var route = sheet.visit(true);
            route.mileage.add(SurveyFixtures.mark(ri.point(150), 10_170_000));
            if (mode == 1) route.mileage.add(SurveyFixtures.mark(ri.point(220), 10_240_000));
            if (mode == 2) {
                route.adopted = new RoutePlan();
                route.adopted.start = new Waypoint(ri.point(50));
                route.adopted.end = new Waypoint(ri.point(250));
                route.adopted.path = List.of(new Leg("main", 50, 250));
            }
            iv.routes.add(route);

            var parts = SavedIntervalRoutes.parts(docs);
            for (var dir : List.of(DOWN, UP)) {
                var part =
                        parts.stream()
                                .filter(
                                        p ->
                                                p.document().stationId() == null
                                                        && p.source().service().direction() == dir)
                                .findFirst()
                                .orElseThrow();
                var reading = SurveyRoutes.mileage(part.document(), part.source()).at(100);
                assertEquals(
                        10_170_000L,
                        reading.after(),
                        "mode=" + mode + " dir=" + dir + " must retain K10+170 calibration");
            }
        }

        // Without any oriented stations, a single-mark auto interval still yields no directed routes.
        UUID line = UUID.randomUUID();
        var unoriented = singleTrackCorridor(line, false, false);
        var iv = unoriented.get(1);
        var sheet = new StationSheet(iv);
        sheet.restoreChoice(unoriented.getFirst().routes.getFirst().service);
        sheet.selectVisitAt(iv.map.rails.getFirst().point(150));
        var route = sheet.visit(true);
        route.mileage.add(SurveyFixtures.mark(iv.map.rails.getFirst().point(150), 10_170_000));
        iv.routes.add(route);
        assertTrue(SavedIntervalRoutes.parts(unoriented).isEmpty());
        assertTrue(SurveySnapshots.area(iv).routes().isEmpty());
    }

    @Test
    void nonBothRoutesRemapMileageReferencesToProjectedBothRoutes() {
        UUID line = UUID.randomUUID();
        var doc = SurveyFixtures.document(line);
        doc.station = UUID.randomUUID();
        doc.name = "甲";
        var main = rail("a1g", "e0", "e1", 0, 75);
        var branch =
                new Rail(
                        "a2g", "e0", "e1", 0, 75, List.of(new Vec3(0, 0, 5), new Vec3(75, 0, 5)));
        doc.map =
                new SurveyRails(
                        List.of(main, branch),
                        List.of(
                                new Gate(main.point(0), true, SignalKind.ENTRY),
                                new Gate(main.point(75), false, SignalKind.ENTRY),
                                new Gate(branch.point(0), true, SignalKind.ENTRY),
                                new Gate(branch.point(75), false, SignalKind.ENTRY)),
                        Set.of());

        var both = new Route(new RouteService(line, BOTH, 0));
        both.adopted = new RoutePlan();
        both.adopted.start = new Waypoint(main.point(0));
        both.adopted.end = new Waypoint(main.point(75));
        both.adopted.path = List.of(new Leg("a1g", 0, 75));
        both.mileage.add(SurveyFixtures.mark(main.point(0), 10_030_000));
        both.mileage.add(SurveyFixtures.mark(main.point(75), 10_105_000));

        // Place DOWN route before BOTH route to ensure reference remapping is order-independent.
        var down = new Route(new RouteService(line, DOWN, 1));
        down.adopted = new RoutePlan();
        down.adopted.start = new Waypoint(branch.point(0));
        down.adopted.end = new Waypoint(branch.point(75));
        down.adopted.path = List.of(new Leg("a2g", 0, 75));
        var refDown = new MileageReference();
        refDown.point = branch.point(30);
        refDown.source = new MileageSource();
        refDown.source.point = main.point(30);
        refDown.source.visit = both.id;
        down.references.add(refDown);

        var up = new Route(new RouteService(line, UP, 1));
        up.adopted = new RoutePlan();
        up.adopted.start = new Waypoint(branch.point(75));
        up.adopted.end = new Waypoint(branch.point(0));
        up.adopted.path = List.of(new Leg("a2g", 75, 0));
        var refUp = new MileageReference();
        refUp.point = branch.point(30);
        refUp.source = new MileageSource();
        refUp.source.point = main.point(30);
        refUp.source.visit = both.id;
        up.references.add(refUp);

        doc.routes.addAll(List.of(down, up, both));
        double downOffset = offsets(down.path(), refDown.point).getFirst();
        double upOffset = offsets(up.path(), refUp.point).getFirst();
        assertEquals("K10+060", SurveyRoutes.mileage(doc, down).at(downOffset).display());
        assertEquals("K10+060", SurveyRoutes.mileage(doc, up).at(upOffset).display());

        var proj = RouteMileage.orientAndProject(doc);
        var projDown =
                proj.routes.stream().filter(r -> r.id.equals(down.id)).findFirst().orElseThrow();
        var projUp =
                proj.routes.stream().filter(r -> r.id.equals(up.id)).findFirst().orElseThrow();
        assertEquals(
                RouteMileage.derivedId(both.id, DOWN), projDown.references.getFirst().source.visit);
        assertEquals(
                RouteMileage.derivedId(both.id, UP), projUp.references.getFirst().source.visit);
        assertTrue(
                proj.routes.stream()
                        .anyMatch(r -> r.id.equals(projDown.references.getFirst().source.visit)));
        assertTrue(
                proj.routes.stream()
                        .anyMatch(r -> r.id.equals(projUp.references.getFirst().source.visit)));
        assertEquals("K10+060", SurveyRoutes.mileage(proj, projDown).at(downOffset).display());
        assertEquals("K10+060", SurveyRoutes.mileage(proj, projUp).at(upOffset).display());

        var snap = SurveySnapshots.area(doc);
        assertEquals(
                "K10+060",
                snap.routes().stream()
                        .filter(r -> r.id().equals(down.id))
                        .findFirst()
                        .orElseThrow()
                        .mileage()
                        .at(downOffset)
                        .display());
        assertEquals(
                "K10+060",
                SurveySnapshots.resolved(List.of(doc)).stream()
                        .filter(p -> p.source().id().equals(down.id))
                        .findFirst()
                        .orElseThrow()
                        .source()
                        .mileage()
                        .at(downOffset)
                        .display());
    }

    @Test
    void surveyDocumentCodecBumpsVersionAndRejectsVersion4Cleanly() {
        var doc = new SurveyDocument();
        var encoded = SurveyDocumentCodec.encode(doc);
        assertEquals(5, SurveyDocumentCodec.VERSION);
        assertEquals(5, encoded.getInt("Version"));
        assertEquals(doc, SurveyDocumentCodec.decode(encoded));

        var legacyV4 = new CompoundTag();
        legacyV4.putInt("Version", 4);
        var visits = new ListTag();
        var legacyRoute = new CompoundTag();
        legacyRoute.putUUID("Id", UUID.randomUUID());
        legacyRoute.putUUID("Line", UUID.randomUUID());
        legacyRoute.putBoolean("Up", false);
        legacyRoute.putBoolean("Decreasing", false);
        visits.add(legacyRoute);
        legacyV4.put("Visits", visits);
        var ex =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> SurveyDocumentCodec.decode(legacyV4));
        assertEquals("Unsupported survey document version 4", ex.getMessage());
    }
}
