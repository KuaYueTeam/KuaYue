package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

class RouteMileageTest {
    private static Rail rail(String edge, double lo, double hi) {
        return new Rail(
                edge, "n" + lo, "n" + hi, lo, hi, List.of(new Vec3(lo, 0, 0), new Vec3(hi, 0, 0)));
    }

    private static MileageMark mark(Point point, long mm) {
        var m = new MileageMark();
        m.point = point;
        m.millimetres = mm;
        return m;
    }

    private static Route adopted(UUID line, boolean dir, Rail rail, boolean forward) {
        var r = new Route(new RouteService(line, dir, 0));
        r.adopted = new RoutePlan();
        double from = forward ? rail.lo() : rail.hi();
        double to = forward ? rail.hi() : rail.lo();
        r.adopted.start = new Waypoint(rail.point(from));
        r.adopted.end = new Waypoint(rail.point(to));
        r.adopted.path = List.of(new Leg(rail.edge(), from, to));
        return r;
    }

    @Test
    void fixedGlobalConventionAndManualDecreasingRemoved() {
        assertEquals("下行", RouteMileage.title(1));
        assertEquals("上行", RouteMileage.title(-1));
        assertThrows(
                NoSuchFieldException.class, () -> SurveyDocument.Route.class.getDeclaredField("decreasing"));
        assertThrows(
                NoSuchMethodException.class,
                () -> SurveyDocument.Route.class.getDeclaredMethod("decreasing"));
        assertThrows(
                NoSuchMethodException.class,
                () -> StationSheet.class.getDeclaredMethod("toggleMileageDirection"));
    }

    @Test
    void gradientNeverReordersDrawnEndpointsOrWaypoints() {
        var line = UUID.randomUUID();
        var r = rail("main", 0, 100);

        // DOWN drawn backwards (100 -> 0) with larger km at 100 and smaller km at 0.
        var down = adopted(line, false, r, false);
        var viaA = new Waypoint(r.point(80));
        viaA.name = "A";
        var viaB = new Waypoint(r.point(20));
        viaB.name = "B";
        down.adopted.via.addAll(List.of(viaA, viaB));
        down.mileage.addAll(List.of(mark(r.point(10), 10_010_000), mark(r.point(90), 10_090_000)));
        var decl = new Declaration();
        decl.local = new Located(r.point(100));
        decl.station = UUID.randomUUID();
        down.declarations.add(decl);
        var ref = new MileageReference();
        ref.point = r.point(50);
        down.references.add(ref);

        var original = down.copy();
        assertEquals(-1, RouteMileage.resolve(down, null).sign());
        assertEquals(original, down);
        assertEquals(-1, PaperMileage.local(down).sign);

        var up = adopted(line, false, r, true);
        up.mileage.addAll(List.of(mark(r.point(10), 10_010_000), mark(r.point(90), 10_090_000)));
        assertEquals(1, RouteMileage.resolve(up, null).sign());
        assertEquals(0, up.adopted.start.point.at(), 1e-9);
        assertEquals(1, PaperMileage.local(up).sign);

        var single = adopted(line, true, r, false);
        single.mileage.addAll(List.of(mark(r.point(20), 5_020_000), mark(r.point(80), 5_080_000)));
        assertEquals(-1, RouteMileage.resolve(single, null).sign());
        assertEquals(100, single.adopted.start.point.at(), 1e-9);
    }

    @Test
    void annotationOnlyIntervalRouteOrientsSectionFromMileage() {
        var line = UUID.randomUUID();
        var r = rail("seg", 0, 100);
        var map =
                new SurveyRails(
                        List.of(r),
                        List.of(
                                new Gate(r.point(0), false, SignalKind.ENTRY),
                                new Gate(r.point(100), true, SignalKind.ENTRY)),
                        Set.of());
        var route = new Route(new RouteService(line, true, 0));
        route.section = new RouteSection(r.point(100), r.point(0), false);
        route.mileage.addAll(List.of(mark(r.point(20), 1_020_000), mark(r.point(80), 1_080_000)));
        var res = RouteMileage.resolve(route, map);
        assertEquals(RouteMileage.Orientation.DECREASING, res.orientation());
        assertEquals(100, route.section.start().at(), 1e-9);
        assertEquals(0, route.section.end().at(), 1e-9);
        assertEquals(List.of(new Leg("seg", 100, 0)), res.path());
    }

    @Test
    void detectsNonMonotonicDuplicateAndSamePositionConflictsWithoutFlipping() {
        var line = UUID.randomUUID();
        var r = rail("main", 0, 100);

        var nonMono = adopted(line, true, r, true);
        nonMono.mileage.addAll(
                List.of(
                        mark(r.point(10), 1_000_000),
                        mark(r.point(50), 1_080_000),
                        mark(r.point(90), 1_040_000)));
        var nmRes = RouteMileage.resolve(nonMono, null);
        assertTrue(nmRes.conflict());
        assertEquals(RouteMileage.CONFLICT_NON_MONOTONIC, nmRes.problem());
        assertEquals(0, nonMono.adopted.start.point.at(), 1e-9);

        var dup = adopted(line, false, r, true);
        dup.mileage.addAll(List.of(mark(r.point(10), 2_000_000), mark(r.point(90), 2_000_000)));
        var dupRes = RouteMileage.resolve(dup, null);
        assertTrue(dupRes.conflict());
        assertEquals(RouteMileage.CONFLICT_DUPLICATE_KM, dupRes.problem());

        var same = adopted(line, false, r, false);
        same.mileage.addAll(List.of(mark(r.point(50), 2_000_000), mark(r.point(50), 2_001_000)));
        var sameRes = RouteMileage.resolve(same, null);
        assertTrue(sameRes.conflict());
        assertEquals(RouteMileage.CONFLICT_SAME_POS, sameRes.problem());
    }

    @Test
    void explicitBreakResetsTheReadingAndSwapsSidesInReverse() {
        var rail = rail("a", 0, 100);
        for (long after : List.of(2_345_000L, 1_023_000L)) {
            var route = adopted(UUID.randomUUID(), false, rail, true);
            var at = mark(rail.point(50), 1_123_000);
            at.after = after;
            route.mileage.addAll(List.of(mark(rail.point(0), 1_073_000), at,
                    mark(rail.point(100), after + 50_000)));
            assertEquals(1, route.sign());
            var forward = PaperMileage.local(route);
            assertEquals(new PaperMileage.Reading(1_123_000L, after), forward.at(50));
            assertEquals(after + 2_000, forward.at(52).after());
            RouteMileage.reverseInPlace(route);
            assertEquals(-1, route.sign());
            var back = PaperMileage.local(route);
            assertEquals(new PaperMileage.Reading(after, 1_123_000L), back.at(50));
            assertEquals(1_121_000L, back.at(52).after());
            assertEquals(100, length(route.path()), EPS);
        }
    }

    @Test
    void aCutWithOppositeLocalCoordinatesUsesPhysicalHeading() {
        var line = UUID.randomUUID();
        var left = rail("left", 0, 50);
        var right = new Rail("right", "far", "cut", 0, 50,
                List.of(new Vec3(100, 0, 0), new Vec3(50, 0, 0)));
        var a = SurveyFixtures.document(line);
        var b = SurveyFixtures.document(line);
        a.station = UUID.randomUUID();
        b.station = UUID.randomUUID();
        var cut = new Point("right", 50, right.xyz(50), left.point(50).key());
        a.map = new SurveyRails(List.of(left),
                List.of(new Gate(left.point(50), false, SignalKind.ENTRY)), Set.of());
        b.map = new SurveyRails(List.of(right),
                List.of(new Gate(cut, false, SignalKind.ENTRY)), Set.of());
        var ra = adopted(line, true, left, true);
        var rb = adopted(line, true, right, false);
        a.routes.add(ra);
        b.routes.add(rb);
        ra.mileage.addAll(List.of(mark(left.point(0), 0), mark(left.point(50), 50_000)));
        rb.mileage.addAll(List.of(mark(right.point(50), 50_000), mark(right.point(0), 100_000)));
        assertTrue(RouteMileage.orientAll(List.of(a, b)).routeProblems().isEmpty());
        rb.mileage.getLast().millimetres = 0;
        assertEquals(Set.of(ra.id, rb.id), RouteMileage.orientAll(List.of(a, b)).routeProblems().keySet());
    }

    @Test
    void propagatesBothOrientationAcrossUnannotatedIntervalAndDetectsConflict() {
        var line = UUID.randomUUID();
        var ra = rail("a", 0, 50);
        var ri = rail("i", 50, 150);
        var rb = rail("b", 150, 200);
        var aEnd = new Point("a", 50, ra.xyz(50), new Point("i", 50, ri.xyz(50)).key());
        var bStart = new Point("b", 150, rb.xyz(150), new Point("i", 150, ri.xyz(150)).key());

        var docA = SurveyFixtures.document(line);
        docA.station = UUID.randomUUID();
        docA.name = "甲";
        docA.map =
                new SurveyRails(
                        List.of(ra),
                        List.of(
                                new Gate(ra.point(0), true, SignalKind.ENTRY),
                                new Gate(aEnd, false, SignalKind.ENTRY)),
                        Set.of());
        var routeA = adopted(line, true, ra, true);
        routeA.mileage.addAll(List.of(mark(ra.point(10), 10_010_000), mark(ra.point(40), 10_040_000)));
        docA.routes.add(routeA);

        var docI = SurveyFixtures.document(line);
        docI.name = "甲乙区间";
        docI.map =
                new SurveyRails(
                        List.of(ri),
                        List.of(
                                new Gate(ri.point(50), false, SignalKind.ENTRY),
                                new Gate(ri.point(150), true, SignalKind.ENTRY)),
                        Set.of());

        var docB = SurveyFixtures.document(line);
        docB.station = UUID.randomUUID();
        docB.name = "乙";
        docB.map =
                new SurveyRails(
                        List.of(rb),
                        List.of(
                                new Gate(bStart, true, SignalKind.ENTRY),
                                new Gate(rb.point(200), false, SignalKind.ENTRY)),
                        Set.of());
        // Station B drawn backwards (200 -> 150) with no marks.
        var routeB = adopted(line, true, rb, false);
        docB.routes.add(routeB);

        var oriented = RouteMileage.orientAll(List.of(docA, docI, docB));
        assertTrue(oriented.routeProblems().isEmpty(), oriented.routeProblems()::toString);
        var bOriented = oriented.documents().get(2).routes.getFirst();
        assertEquals(200, bOriented.adopted.start.point.at(), 1e-9);
        assertEquals(150, bOriented.adopted.end.point.at(), 1e-9);
        assertEquals(-1, oriented.result(docB.id, routeB.id).sign());
        // Source document remains unmodified.
        assertEquals(200, routeB.adopted.start.point.at(), 1e-9);
    }
}
