package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;

import com.simibubi.create.content.trains.graph.TrackNodeLocation;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.Level;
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
        var routeA = new Route(new RouteService(line, true, 0));
        routeA.adopted = new RoutePlan();
        routeA.adopted.path = List.of(new Leg("main", 50, 0));
        routeA.adopted.start = new Waypoint(ra.point(50));
        routeA.adopted.end = new Waypoint(ra.point(0));
        a.centres.add(new Located(ra.point(25)));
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
            var routeI = new Route(new RouteService(line, true, 0));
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
        var routeB = new Route(new RouteService(line, true, 0));
        routeB.adopted = new RoutePlan();
        routeB.adopted.path = List.of(new Leg("main", 300, 250));
        routeB.adopted.start = new Waypoint(rb.point(300));
        routeB.adopted.end = new Waypoint(rb.point(250));
        b.centres.add(new Located(rb.point(275)));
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
        var routeA = new Route(new RouteService(otherLine, false, 0));
        routeA.adopted = new RoutePlan();
        routeA.adopted.start = new Waypoint(ra.point(0));
        routeA.adopted.end = new Waypoint(ra.point(50));
        routeA.adopted.path = List.of(new Leg("other_main", 0, 50));
        a.centres.add(new Located(ra.point(25)));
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
        var routeB = new Route(new RouteService(otherLine, false, 0));
        routeB.adopted = new RoutePlan();
        routeB.adopted.start = new Waypoint(rb.point(150));
        routeB.adopted.end = new Waypoint(rb.point(200));
        routeB.adopted.path = List.of(new Leg("other_main", 150, 200));
        b.centres.add(new Located(rb.point(175)));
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
        a.routes.getFirst().service = new RouteService(line, false, 0);
        a.routes.getFirst().adopted.start = new Waypoint(a.map.rails.getFirst().point(0));
        a.routes.getFirst().adopted.end = new Waypoint(a.map.rails.getFirst().point(50));
        a.routes.getFirst().adopted.path = List.of(new Leg("main", 0, 50));
        b.routes.getFirst().service = new RouteService(line, false, 0);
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
            for (int dir : List.of(1, -1)) {
                var part =
                        parts.stream()
                                .filter(
                                        p ->
                                                p.document().stationId() == null
                                                        && p.source().sign() == dir)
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
        var returning = new Rail("a3g", "e2", "e3", 0, 75,
                List.of(new Vec3(0, 0, 10), new Vec3(75, 0, 10)));
        doc.map =
                new SurveyRails(
                        List.of(main, branch, returning),
                        List.of(
                                new Gate(main.point(0), true, SignalKind.ENTRY),
                                new Gate(main.point(75), false, SignalKind.ENTRY),
                                new Gate(branch.point(0), true, SignalKind.ENTRY),
                                new Gate(branch.point(75), false, SignalKind.ENTRY),
                                new Gate(returning.point(0), true, SignalKind.ENTRY),
                                new Gate(returning.point(75), false, SignalKind.ENTRY)),
                        Set.of());

        var both = new Route(new RouteService(line, true, 0));
        both.adopted = new RoutePlan();
        both.adopted.start = new Waypoint(main.point(0));
        both.adopted.end = new Waypoint(main.point(75));
        both.adopted.path = List.of(new Leg("a1g", 0, 75));
        both.mileage.add(SurveyFixtures.mark(main.point(0), 10_030_000));
        both.mileage.add(SurveyFixtures.mark(main.point(75), 10_105_000));

        // Place DOWN route before BOTH route to ensure reference remapping is order-independent.
        var down = new Route(new RouteService(line, false, 1));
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
        down.mileage.add(SurveyFixtures.mark(branch.point(50), 10_080_000));
        down.mileage.add(SurveyFixtures.mark(branch.point(75), 10_105_000));

        var up = new Route(new RouteService(line, false, 1));
        up.adopted = new RoutePlan();
        up.adopted.start = new Waypoint(returning.point(75));
        up.adopted.end = new Waypoint(returning.point(0));
        up.adopted.path = List.of(new Leg("a3g", 75, 0));
        var refUp = new MileageReference();
        refUp.point = returning.point(30);
        refUp.source = new MileageSource();
        refUp.source.point = main.point(30);
        refUp.source.visit = both.id;
        up.references.add(refUp);
        up.mileage.add(SurveyFixtures.mark(returning.point(0), 10_030_000));
        up.mileage.add(SurveyFixtures.mark(returning.point(20), 10_050_000));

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
                RouteMileage.derivedId(both.id, 1), projDown.references.getFirst().source.visit);
        assertEquals(
                RouteMileage.derivedId(both.id, -1), projUp.references.getFirst().source.visit);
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
        assertEquals(6, SurveyDocumentCodec.VERSION);
        assertEquals(6, encoded.getInt("SchemaVersion"));
        assertEquals(doc, SurveyDocumentCodec.decode(encoded));

        var legacyV4 = new CompoundTag();
        legacyV4.putInt("SchemaVersion", 4);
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

    @Test
    void localDrawingsIsIdempotentAndIndependentOfOtherSheetsInAtlas() {
        UUID line = UUID.randomUUID();
        UUID gateAId = UUID.randomUUID(), termAId = UUID.randomUUID(), headAId = UUID.randomUUID();
        UUID gateBId = UUID.randomUUID(), termBId = UUID.randomUUID(), headBId = UUID.randomUUID();

        var ra = rail("main", "a0", "a1", 0, 50);
        var ri = rail("main", "a1", "b0", 50, 250);
        var rb = rail("main", "b0", "b1", 250, 300);

        var headA = new AxlePoint(ra.point(50), false, headAId);
        var headB = new AxlePoint(rb.point(250), true, headBId);
        var termA = new Terminal(termAId, gateAId, headA, true, "下行");
        var termB = new Terminal(termBId, gateBId, headB, true, "上行");
        var gateA = new Gate(ra.point(50), false, SignalKind.ENTRY, gateAId, "XF", null, termA);
        var gateB = new Gate(rb.point(250), true, SignalKind.ENTRY, gateBId, "Y", null, termB);

        var docA = SurveyFixtures.document(line);
        docA.station = UUID.randomUUID();
        docA.name = "甲";
        docA.dimension = "minecraft:overworld";
        docA.map =
                new SurveyRails(
                        List.of(ra), List.of(gateA), List.of(), Set.of(), Map.of(), List.of(),
                        List.of(headA));

        var docAB = SurveyFixtures.document(line);
        docAB.name = "甲乙区间";
        docAB.dimension = "minecraft:overworld";
        docAB.map =
                new SurveyRails(
                        List.of(ri),
                        List.of(
                                new Gate(ri.point(50), false, SignalKind.ENTRY, gateAId, "XF", null, termA),
                                new Gate(ri.point(250), true, SignalKind.ENTRY, gateBId, "Y", null, termB)),
                        List.of(),
                        Set.of(),
                        Map.of(),
                        List.of(),
                        List.of(headA, headB));

        var docB = SurveyFixtures.document(line);
        docB.station = UUID.randomUUID();
        docB.name = "乙";
        docB.dimension = "minecraft:overworld";
        docB.map =
                new SurveyRails(
                        List.of(rb), List.of(gateB), List.of(), Set.of(), Map.of(), List.of(),
                        List.of(headB));

        var abOnly = SurveyDocument.localDrawings(List.of(docAB));
        var withA = SurveyDocument.localDrawings(List.of(docA, docAB));
        var withAB = SurveyDocument.localDrawings(List.of(docA, docAB, docB));

        var localAB = abOnly.getFirst();
        assertEquals(localAB, withA.get(1), "presence of Station A must not alter Interval AB");
        assertEquals(localAB, withAB.get(1), "presence of Station A & B must not alter Interval AB");

        assertEquals(abOnly, SurveyDocument.localDrawings(abOnly), "idempotent on [AB]");
        assertEquals(withA, SurveyDocument.localDrawings(withA), "idempotent on [A, AB]");
        assertEquals(withAB, SurveyDocument.localDrawings(withAB), "idempotent on [A, AB, B]");

        assertTrue(localAB.map().axleCounters.isEmpty(), "remote axle heads must be stripped");
        assertEquals(2, localAB.map().gates.size());
        var expectedTermIds = Map.of(ri.point(50).key(), termAId, ri.point(250).key(), termBId);
        for (var gate : localAB.map().gates) {
            assertNotEquals(gateAId, gate.id());
            assertNotEquals(gateBId, gate.id());
            assertTrue(gate.number().startsWith("界"));
            assertNull(gate.configuration());
            assertNull(gate.terminal(), "an interval cannot retain the station terminal");
            assertEquals(gate.cutId(), gate.id());
            assertNotEquals(expectedTermIds.get(gate.point().key()), gate.id());
        }

        // Inward station equipment remains intact.
        var localA = withAB.get(0);
        assertEquals(List.of(headA), localA.map().axleCounters);
        assertEquals(gateA, localA.map().gates.getFirst());
        var localB = withAB.get(2);
        assertEquals(List.of(headB), localB.map().axleCounters);
        assertEquals(gateB, localB.map().gates.getFirst());
    }

    @Test
    void duplicateUnannotatedIntervalCannotBypassMileageConflict() {
        // Case 1: duplicate unannotated copy with same edge names; unrelated line still resolves.
        UUID badLine = UUID.randomUUID();
        var docs = new ArrayList<>(singleTrackCorridor(badLine, true, false));
        var badSheet = docs.get(1);
        var ri = badSheet.map.rails.getFirst();
        var sheet = new StationSheet(badSheet);
        sheet.restoreChoice(docs.getFirst().routes.getFirst().service);
        sheet.selectVisitAt(ri.point(150));
        var badAnn = sheet.visit(true);
        badAnn.mileage.addAll(
                List.of(
                        SurveyFixtures.mark(ri.point(60), 10_110_000),
                        SurveyFixtures.mark(ri.point(120), 10_999_000),
                        SurveyFixtures.mark(ri.point(180), 10_230_000)));
        badSheet.routes.add(badAnn);
        assertTrue(RouteMileage.orientAll(docs).result(badSheet.id, badAnn.id).conflict());

        var duplicateSheet = SurveyFixtures.document(badLine);
        duplicateSheet.name = "甲乙区间(重复空图)";
        duplicateSheet.map = badSheet.map;
        docs.add(duplicateSheet);

        UUID goodLine = UUID.randomUUID();
        var normal = parallelNormalCorridor(goodLine, 20);
        duplicateSheet.lines.addAll(normal.getFirst().lines);
        var combinedRails = new ArrayList<>(duplicateSheet.map.rails);
        combinedRails.addAll(normal.get(1).map.rails);
        var combinedGates = new ArrayList<>(duplicateSheet.map.gates);
        combinedGates.addAll(normal.get(1).map.gates);
        duplicateSheet.map = new SurveyRails(combinedRails, combinedGates, Set.of());
        docs.add(normal.get(0));
        docs.add(normal.get(2));

        var parts = SavedIntervalRoutes.parts(docs);
        assertTrue(
                parts.stream()
                        .noneMatch(
                                p ->
                                        p.document().stationId() == null
                                                && p.source().service().line().equals(badLine)),
                "duplicate unannotated interval sheet must not bypass mileage conflict");
        assertTrue(
                parts.stream()
                        .anyMatch(
                                p ->
                                        p.document().stationId() == null
                                                && p.source().service().line().equals(goodLine)),
                "unrelated line on the duplicate sheet must still resolve cleanly");

        // Case 2: independent duplicate survey with different synthetic edge names sharing RailRef.
        UUID refLine = UUID.randomUUID();
        var nodeA = new TrackNodeLocation(50, 0, 0).in(Level.OVERWORLD);
        var nodeB = new TrackNodeLocation(250, 0, 0).in(Level.OVERWORLD);
        var refA = new RailRef(nodeA, nodeB, 0, true);
        var refStA = new Rail("st_a", "a0", "a1", 0, 50,
                List.of(new Vec3(0, 0, 0), new Vec3(50, 0, 0)),
                new RailRef(new TrackNodeLocation(0, 0, 0).in(Level.OVERWORLD), nodeB, 0, true));
        var refIv1 = new Rail("iv_edge_1", "a1", "b0", 0, 200,
                List.of(new Vec3(50, 0, 0), new Vec3(250, 0, 0)), refA);
        var refIv2 = new Rail("iv_edge_2", "x1", "x0", 0, 200,
                List.of(new Vec3(50, 0, 0), new Vec3(250, 0, 0)), refA);
        var refStB = new Rail("st_b", "b0", "b1", 0, 50,
                List.of(new Vec3(250, 0, 0), new Vec3(300, 0, 0)),
                new RailRef(nodeB, new TrackNodeLocation(300, 0, 0).in(Level.OVERWORLD), 0, true));

        var stA = SurveyFixtures.document(refLine);
        stA.station = UUID.randomUUID();
        stA.name = "戊";
        stA.map = new SurveyRails(List.of(refStA), List.of(
                new Gate(refStA.point(0), true, SignalKind.ENTRY, UUID.randomUUID(), "X"),
                new Gate(refStA.point(50), false, SignalKind.ENTRY, UUID.randomUUID(), "XF")), Set.of());
        var rA = new Route(new RouteService(refLine, true, 0));
        rA.adopted = new RoutePlan();
        rA.adopted.start = new Waypoint(refStA.point(0));
        rA.adopted.end = new Waypoint(refStA.point(50));
        rA.adopted.path = List.of(new Leg("st_a", 0, 50));
        rA.mileage.add(SurveyFixtures.mark(refStA.point(0), 20_000_000));
        rA.mileage.add(SurveyFixtures.mark(refStA.point(50), 20_050_000));
        stA.routes.add(rA);

        var ivConflict = SurveyFixtures.document(refLine);
        ivConflict.name = "戊己区间1";
        ivConflict.map = new SurveyRails(List.of(refIv1), List.of(
                new Gate(refIv1.point(0), false, SignalKind.ENTRY, UUID.randomUUID(), "XF"),
                new Gate(refIv1.point(200), true, SignalKind.ENTRY, UUID.randomUUID(), "Y")), Set.of());
        var ann = new Route(new RouteService(refLine, true, 0));
        ann.mileage.addAll(List.of(
                SurveyFixtures.mark(refIv1.point(20), 20_070_000),
                SurveyFixtures.mark(refIv1.point(80), 20_999_000),
                SurveyFixtures.mark(refIv1.point(140), 20_190_000)));
        ivConflict.routes.add(ann);

        var ivCleanDup = SurveyFixtures.document(refLine);
        ivCleanDup.name = "戊己区间2";
        ivCleanDup.map = new SurveyRails(List.of(refIv2), List.of(
                new Gate(refIv2.point(0), false, SignalKind.ENTRY, UUID.randomUUID(), "XF2"),
                new Gate(refIv2.point(200), true, SignalKind.ENTRY, UUID.randomUUID(), "Y2")), Set.of());

        var stB = SurveyFixtures.document(refLine);
        stB.station = UUID.randomUUID();
        stB.name = "己";
        stB.map = new SurveyRails(List.of(refStB), List.of(
                new Gate(refStB.point(0), true, SignalKind.ENTRY, UUID.randomUUID(), "Y"),
                new Gate(refStB.point(50), false, SignalKind.ENTRY, UUID.randomUUID(), "YF")), Set.of());
        var rB = new Route(new RouteService(refLine, true, 0));
        rB.adopted = new RoutePlan();
        rB.adopted.start = new Waypoint(refStB.point(0));
        rB.adopted.end = new Waypoint(refStB.point(50));
        rB.adopted.path = List.of(new Leg("st_b", 0, 50));
        stB.routes.add(rB);

        var refDocs = List.of(stA, ivConflict, ivCleanDup, stB);
        assertTrue(RouteMileage.orientAll(refDocs).result(ivConflict.id, ann.id).conflict());
        assertTrue(
                SavedIntervalRoutes.parts(refDocs).stream()
                        .noneMatch(p -> p.document().stationId() == null),
                "duplicate survey with different edge names sharing RailRef must not bypass conflict");
    }

    @Test
    void singleMarkAutoIntervalSuppressesMissingBothMarksOnlyWhenConnectedToOrientedBoth() {
        // Directly connected to oriented BOTH Station A.
        UUID line = UUID.randomUUID();
        var connected = singleTrackCorridor(line, true, false);
        var iv = connected.get(1);
        var ri = iv.map.rails.getFirst();
        var sheet = new StationSheet(iv);
        sheet.restoreChoice(connected.getFirst().routes.getFirst().service);
        sheet.selectVisitAt(ri.point(150));
        var markRoute = sheet.visit(true);
        markRoute.mileage.add(SurveyFixtures.mark(ri.point(150), 10_170_000));
        iv.routes.add(markRoute);
        assertTrue(
                RouteMileage.orientAll(connected).routeProblems().isEmpty(),
                "valid single-mark auto interval connected to oriented BOTH station must have no problem");

        // Transitively connected through another unannotated interval sheet (A -> iv1 -> iv2 -> B).
        UUID chainLine = UUID.randomUUID();
        var chain = new ArrayList<>(singleTrackCorridor(chainLine, true, false));
        var r1 = rail("main", "a1", "m0", 50, 150);
        var r2 = rail("main", "m0", "b0", 150, 250);
        var iv1 = SurveyFixtures.document(chainLine);
        iv1.name = "甲中区间";
        iv1.map = new SurveyRails(List.of(r1), List.of(
                new Gate(r1.point(50), false, SignalKind.ENTRY, UUID.randomUUID(), "XF")), List.of(),
                Set.of(), Map.of(), List.of(r1.point(150)));
        var iv2 = SurveyFixtures.document(chainLine);
        iv2.name = "中乙区间";
        iv2.map = new SurveyRails(List.of(r2), List.of(
                new Gate(r2.point(250), true, SignalKind.ENTRY, UUID.randomUUID(), "Y")), List.of(),
                Set.of(), Map.of(), List.of(r2.point(150)));
        var chainMark = new Route(new RouteService(chainLine, true, 0));
        chainMark.mileage.add(SurveyFixtures.mark(r2.point(200), 10_200_000));
        iv2.routes.add(chainMark);
        chain.set(1, iv1);
        chain.add(2, iv2);
        assertTrue(
                RouteMileage.orientAll(chain).routeProblems().isEmpty(),
                "valid single-mark auto interval transitively connected to oriented BOTH station must have no problem");

        // Isolated fragment on the same sheet as a connected fragment must still report MISSING_BOTH_MARKS.
        var extraRail = new Rail("iso", "i0", "i1", 0, 100,
                List.of(new Vec3(0, 0, 50), new Vec3(100, 0, 50)));
        var mixedDocs = new ArrayList<>(connected);
        var mixedIv = mixedDocs.get(1);
        var rails = new ArrayList<>(mixedIv.map.rails);
        rails.add(extraRail);
        var gates = new ArrayList<>(mixedIv.map.gates);
        gates.add(new Gate(extraRail.point(0), false, SignalKind.ENTRY, UUID.randomUUID(), "I0"));
        gates.add(new Gate(extraRail.point(100), true, SignalKind.ENTRY, UUID.randomUUID(), "I1"));
        mixedIv.map = new SurveyRails(rails, gates, Set.of());
        var isoRoute = new Route(new RouteService(line, true, 0));
        isoRoute.mileage.add(SurveyFixtures.mark(extraRail.point(50), 99_000_000));
        mixedIv.routes.add(isoRoute);
        var mixedProblems = RouteMileage.orientAll(mixedDocs).routeProblems();
        assertNull(mixedProblems.get(markRoute.id));
        assertEquals(RouteMileage.MISSING_BOTH_MARKS, mixedProblems.get(isoRoute.id));

        // Standalone isolated single-mark interval with no oriented station keeps MISSING_BOTH_MARKS.
        UUID soloLine = UUID.randomUUID();
        var solo = singleTrackCorridor(soloLine, false, false);
        var soloIv = solo.get(1);
        var soloRoute = new Route(new RouteService(soloLine, true, 0));
        soloRoute.mileage.add(SurveyFixtures.mark(soloIv.map.rails.getFirst().point(150), 10_170_000));
        soloIv.routes.add(soloRoute);
        assertEquals(
                RouteMileage.MISSING_BOTH_MARKS,
                RouteMileage.orientAll(solo).routeProblems().get(soloRoute.id));
    }

    @Test
    void aNoticeCanUseAnIsolatedIntervalButCannotRestoreARejectedLine() {
        var line = UUID.randomUUID();
        var docs = singleTrackCorridor(line, true, true);
        var interval = docs.get(1);
        var rail = interval.map.rails.getFirst();
        var manual = interval.routes.getFirst();
        manual.service = new RouteService(line, false, 0);
        manual.mileage.add(SurveyFixtures.mark(rail.point(60), 10_060_000));
        manual.mileage.add(SurveyFixtures.mark(rail.point(180), 10_180_000));
        var solo = SurveySnapshots.forNotices(List.of(interval));
        assertEquals(1, solo.size());
        assertEquals(Optional.of(Set.of()), solo.getFirst().successors());
        manual.mileage.add(SurveyFixtures.mark(rail.point(100), 10_800_000));
        assertTrue(RouteMileage.orientAll(docs).result(interval, manual).conflict());
        var charts = SurveySnapshots.forNotices(docs);
        assertFalse(charts.stream().anyMatch(p -> p.document().stationId() == null
                && p.source().sign() > 0));
        assertTrue(charts.stream().anyMatch(p -> p.document().stationId() == null
                && p.source().sign() < 0));
        assertTrue(SurveySnapshots.forNotices(List.of(interval)).isEmpty());
    }

    @Test
    void separatelyMonotoneScansCannotProduceAnInconsistentInterval() {
        var docs = new ArrayList<>(singleTrackCorridor(UUID.randomUUID(), true, false));
        var left = docs.get(1);
        var right = left.copy();
        right.id = UUID.randomUUID();
        docs.add(right);
        var m = left.map.rails.getFirst();
        var a = new SurveyDocument.Route(new RouteService(left.lines.getFirst().id(), true, 0));
        var b = new SurveyDocument.Route(a.service);
        a.mileage.add(SurveyFixtures.mark(m.point(60), 10_060_000));
        a.mileage.add(SurveyFixtures.mark(m.point(110), 10_800_000));
        b.mileage.add(SurveyFixtures.mark(m.point(160), 10_160_000));
        b.mileage.add(SurveyFixtures.mark(m.point(230), 10_230_000));
        left.routes.add(a);
        right.routes.add(b);
        assertTrue(RouteMileage.orientAll(docs).routeProblems().isEmpty());
        var error = assertThrows(IllegalArgumentException.class, () -> SavedIntervalRoutes.parts(docs));
        assertTrue(error.getMessage().contains(RouteMileage.CONFLICT_NON_MONOTONIC));
    }

    @Test
    void calibratedMainLinesCheckBothSidesOfTheSameCutRegardlessOfAtlasOrder() {
        for (boolean stationIncreasing : List.of(true, false)) {
            var docs = singleTrackCorridor(UUID.randomUUID(), true, true);
            var a = docs.getFirst();
            var b = docs.get(1);
            var ra = a.routes.getFirst();
            var rb = b.routes.getFirst();
            if (!stationIncreasing) {
                for (var mark : ra.mileage) mark.millimetres = 21_000_000 - mark.millimetres;
            }
            var rail = b.map.rails.getFirst();
            rb.mileage.add(SurveyFixtures.mark(rail.point(60), stationIncreasing ? 10_080_000 : 10_050_000));
            rb.mileage.add(SurveyFixtures.mark(rail.point(90), stationIncreasing ? 10_050_000 : 10_080_000));
            for (var pair : List.of(List.of(a, b), List.of(b, a))) {
                var result = RouteMileage.orientAll(pair);
                assertEquals(RouteMileage.CONFLICT_NEIGHBOR, result.routeProblems().get(ra.id));
                assertEquals(RouteMileage.CONFLICT_NEIGHBOR, result.routeProblems().get(rb.id));
                assertTrue(result.result(a, ra).conflict());
                assertTrue(result.result(b, rb).conflict());
                assertTrue(SurveySnapshots.resolved(pair).isEmpty());
            }
            // A separately numbered passage cannot contradict this passage.
            rb.service = new RouteService(ra.service.line(), true, 1);
            assertTrue(RouteMileage.orientAll(List.of(a, b)).routeProblems().isEmpty());
            rb.service = ra.service;
            for (var mark : rb.mileage) mark.millimetres = 30_000_000 - mark.millimetres;
            assertTrue(RouteMileage.orientAll(List.of(a, b)).routeProblems().isEmpty());
            assertEquals(50, rb.adopted.start.point.at());
        }
    }

    @Test
    void opposingStationCalibrationsConflictAcrossAnUnmarkedInterval() {
        var docs = singleTrackCorridor(UUID.randomUUID(), true, false);
        var b = docs.getLast();
        var rail = b.map.rails.getFirst();
        var route = b.routes.getFirst();
        route.mileage.add(SurveyFixtures.mark(rail.point(250), 12_000_000));
        route.mileage.add(SurveyFixtures.mark(rail.point(300), 11_950_000));
        var result = RouteMileage.orientAll(docs);
        assertTrue(result.result(b, route).conflict());
        assertTrue(result.result(docs.getFirst(), docs.getFirst().routes.getFirst()).conflict());
    }
}
