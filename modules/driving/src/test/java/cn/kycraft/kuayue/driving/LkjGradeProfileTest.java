package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.drive.TrainGradeModel;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LkjGradeProfileTest {
    private static final double EPS = 1e-10;
    static LkjGradeProfile.Segment c(double start, double end, double contribution) {
        return new LkjGradeProfile.Segment(start, end, contribution);
    }
    static LkjRouteGrades.Segment slope(double start, double end, double permille) {
        return new LkjRouteGrades.Segment(start, end, permille);
    }
    static LkjCurve.Route route(double origin, double target, int direction, LkjGradeProfile profile,
                                LkjCurve.Context context) {
        return new LkjCurve.Route(origin, 120, List.of(new LkjCurve.Target("stop", target, 0, true)),
                LkjVehicleData.BrakeMode.SERVICE, context, direction, profile);
    }

    @Test void partialOverlapsShortSlopesAndEverySampleHaveTheirOwnIntegral() {
        var p = new LkjGradeProfile(List.of(c(0, 50, 2), c(50, 60, -4), c(60, 120, 0)));
        assertEquals(10, p.work(25, 100).orElseThrow(), EPS); // 25*2 + 10*(-4).
        assertEquals(10. / 75, p.average(25, 100).orElseThrow(), EPS);
        assertEquals(-20, p.work(55, 100).orElseThrow(), EPS);
        assertEquals(0, p.work(60, 100).orElseThrow(), EPS);
        assertEquals(-4, p.average(50, 60).orElseThrow(), EPS);
        assertEquals(0, p.average(120, 120).orElseThrow(), EPS);
        assertEquals(0, p.average(150, 120).orElseThrow(), EPS);
        assertTrue(p.work(0, 121).isEmpty());
    }

    @Test void equalOppositeSlopesCancelForNativeAndSimurailButLoconauticsKeepsDownhill() {
        var grades = new LkjRouteGrades(List.of(slope(0, 50, 100), slope(50, 100, -100)));
        assertEquals(0, grades.ahead(0, 1, 100, TrainGradeModel.lattice()).average(0, 100).orElseThrow(), EPS);
        var simu = TrainGradeModel.vertical(TrainGradeModel.Backend.SIMURAIL, 0, -4, 0);
        var loco = TrainGradeModel.vertical(TrainGradeModel.Backend.LOCONAUTICS, 0, -4, 0);
        assertEquals(0, grades.ahead(0, 1, 100, simu).average(0, 100).orElseThrow(), EPS);
        assertEquals(-.2 / Math.sqrt(1.01), grades.ahead(0, 1, 100, loco).average(0, 100).orElseThrow(), EPS);
        assertEquals(4 * .1 / Math.sqrt(1.01), grades.ahead(0, 1, 100, simu).average(0, 50).orElseThrow(), EPS);
    }

    @Test void clippingTranslationAndReverseTravelRetainSlopePositionsAndSigns() {
        var data = new LkjRouteGrades(List.of(slope(1000, 1100, 20), slope(1100, 1200, -30)));
        var model = TrainGradeModel.lattice();
        var forward = data.ahead(1050, 1, 100, model);
        var shifted = new LkjRouteGrades(List.of(slope(0, 100, 20), slope(100, 200, -30)))
                .ahead(50, 1, 100, model);
        assertEquals(forward, shifted);
        var reverse = data.ahead(1150, -1, 100, model);
        assertEquals(List.of(c(0, 50, model.contribution(30)), c(50, 100, model.contribution(-20))), reverse.segments());
        var state = new LkjCurveState();
        state.configure(LkjCurveTest.vehicle(1), route(1150, 1050, -1, null, LkjCurveTest.CONTEXT), data, model);
        var input = LkjCurveIntegrationTest.roundTrip(state.snapshot(true));
        assertEquals(100, input.runtime().targets().getFirst().distanceAheadMeters());
        assertEquals(state.view(true), new LkjCurveCalculators.Cache().view(input));
    }

    @Test void missingCoverageIsUnknownEvenForZeroContributionAndVehicleDataIsNeverInvented() {
        var state = new LkjCurveState();
        var r = route(0, 100, 1, null, LkjCurveTest.CONTEXT);
        state.configure(null, r, null, TrainGradeModel.create());
        assertEquals(LkjCurve.Status.VEHICLE_UNCONFIGURED, state.snapshot(true).status());
        state.vehicleData = LkjCurveTest.vehicle(1);
        assertEquals(LkjCurve.Status.GRADE_UNAVAILABLE, state.snapshot(true).status());
        var gap = new LkjRouteGrades(List.of(slope(0, 40, 0), slope(50, 100, 0)));
        state.updateRoute(r, gap);
        assertEquals(LkjCurve.Status.GRADE_UNAVAILABLE, state.snapshot(true).status());
        var profile = gap.ahead(0, 1, 100, TrainGradeModel.create());
        assertTrue(profile.average(0, 100).isEmpty());
        assertTrue(profile.average(45, 55).isEmpty());
        assertEquals(0, profile.average(50, 100).orElseThrow());
        state.updateRoute(r, new LkjRouteGrades(List.of(slope(0, 100, 0))));
        assertEquals(LkjCurve.Status.READY, state.snapshot(true).status());
        state.selectGradeModel(TrainGradeModel.unsupported());
        assertEquals(LkjCurve.Status.GRADE_UNSUPPORTED, state.snapshot(true).status());
    }

    @Test void responseReserveDoesNotEraseDownhillWorkWithinTheResponseDistance() {
        // v=20m/s, target=0, braking=1m/s², response=2s => R=40m, D=250m.
        // A 10m downhill section contributes -20m²/s² anywhere in the interval.
        // Available work = 1*(250-40)-20=190, below the required 200: 72km/h must fail.
        var context = new LkjCurve.Context(0, 0, 1, 0, true, 0);
        var early = new LkjGradeProfile(List.of(c(0, 10, -2), c(10, 250, 0)));
        var late = new LkjGradeProfile(List.of(c(0, 100, 0), c(100, 110, -2), c(110, 250, 0)));
        var vehicle = LkjCurveTest.vehicle(1);
        var earlyRoute = route(0, 250, 1, early, context);
        var lateRoute = route(0, 250, 1, late, context);
        assertEquals(70, LkjCurve.at(vehicle, earlyRoute, 0).allowedSpeedKph());
        assertEquals(70, LkjCurve.at(vehicle, lateRoute, 0).allowedSpeedKph());
        // At x=20 the early downhill is behind us, but the late downhill still contributes.
        assertTrue(LkjCurve.at(vehicle, earlyRoute, 20).allowedSpeedKph()
                > LkjCurve.at(vehicle, lateRoute, 20).allowedSpeedKph());
        assertEquals(-20, late.work(20, 250).orElseThrow());
        assertEquals(0, early.work(20, 250).orElseThrow());
        // The old average applied only over D-R would give 193.2 rather than the correct 190.
        assertEquals(190, 250 - 40 + early.work(0, 250).orElseThrow());
    }

    @Test void intervalGradeChangesInvalidateTheOldMonotoneSearchCap() {
        var p = new LkjGradeProfile(List.of(c(0, 100, -2), c(100, 150, 0)));
        var r = route(0, 150, 1, p, LkjCurveTest.CONTEXT);
        var vehicle = LkjCurveTest.vehicle(1);
        var view = LkjCurve.calculate(vehicle, r);
        assertEquals(0, view.points().getFirst().allowedSpeedKph());
        assertEquals(32, view.points().get(7).allowedSpeedKph()); // x=109.375m, after adverse segment.
        for (var point : view.points()) assertEquals(LkjCurve.at(vehicle, r, point.distanceAheadMeters()), point);
    }

    @Test void targetsAtDifferentDistancesAndExplicitOverridesUseIndependentWork() {
        var p = new LkjGradeProfile(List.of(c(0, 100, .5), c(100, 300, -.5)));
        assertEquals(50, p.work(0, 100).orElseThrow());
        assertEquals(-50, p.work(0, 300).orElseThrow());
        var state = new LkjCurveState();
        var targets = List.of(new LkjCurve.Target("short", 100, 0, true),
                new LkjCurve.Target("far", 300, 0, true, ctx -> -.9));
        var route = new LkjCurve.Route(0, 120, targets, LkjVehicleData.BrakeMode.SERVICE, LkjCurveTest.CONTEXT);
        state.configure(LkjCurveTest.vehicle(1), route, new LkjRouteGrades(List.of(slope(0, 100, 0))), TrainGradeModel.create());
        var input = state.snapshot(true); // Coverage beyond 100 is not needed for the explicit far override.
        assertEquals(LkjCurve.Status.READY, input.status());
        assertFalse(input.runtime().targets().getFirst().gradeOverride());
        assertTrue(input.runtime().targets().getLast().gradeOverride());
        assertEquals(state.view(true), new LkjCurveCalculators.Cache().view(LkjCurveIntegrationTest.roundTrip(input)));
        state.updateRoute(route(400, 300, 1, null, LkjCurveTest.CONTEXT), null);
        assertEquals(0, state.view(true).points().getFirst().allowedSpeedKph()); // Passed, no divide by zero.
    }

    @Test void explicitProfileAndPolicyUpdatesDoNotResendVehicleInitialization() {
        var model = TrainGradeModel.vertical(TrainGradeModel.Backend.SIMURAIL, 0, -4, 0);
        var state = new LkjCurveState();
        var r = route(0, 200, 1, null, LkjCurveTest.CONTEXT);
        state.configure(LkjCurveTest.vehicle(1), r, new LkjRouteGrades(List.of(slope(0, 200, 100))), model);
        var sender = new LkjCurveSync.Sender();
        var receiver = new LkjCurveSync.Receiver();
        var cache = new LkjCurveCalculators.Cache();
        var first = sender.update(state.snapshot(true));
        assertNotNull(first.initialization());
        var before = cache.view(receiver.accept(LkjCurveSyncTest.roundTrip(first)));
        state.selectGradeModel(TrainGradeModel.vertical(TrainGradeModel.Backend.LOCONAUTICS, 0, -4, 0));
        var switched = sender.update(state.snapshot(true));
        assertNull(switched.initialization());
        var after = cache.view(receiver.accept(LkjCurveSyncTest.roundTrip(switched)));
        assertTrue(before.points().getFirst().allowedSpeedKph() > after.points().getFirst().allowedSpeedKph());
        state.updateRoute(r, new LkjRouteGrades(List.of(slope(0, 50, 0), slope(50, 200, -100))));
        var changed = sender.update(state.snapshot(true));
        assertNull(changed.initialization());
        assertEquals(state.view(true), cache.view(receiver.accept(LkjCurveSyncTest.roundTrip(changed))));
        state.selectGradeModel(TrainGradeModel.unsupported());
        assertEquals(LkjCurve.Status.GRADE_UNSUPPORTED, cache.view(receiver.accept(sender.update(state.snapshot(true)))).status());
    }

    @Test void equalContributionSegmentsMergeBeforeTheWireBoundAndGapsNeverMerge() {
        var sections = new ArrayList<LkjRouteGrades.Segment>();
        for (int i = 0; i < 1000; i++) sections.add(slope(i, i + 1, i % 2 == 0 ? 10 : -10));
        var grades = new LkjRouteGrades(sections);
        assertEquals(1, grades.ahead(200, 1, 500, TrainGradeModel.create()).segments().size());
        assertEquals(10, grades.ahead(200, 1, 10, TrainGradeModel.lattice()).segments().size());
        assertThrows(IllegalArgumentException.class, () -> grades.ahead(200, 1, 500, TrainGradeModel.lattice()));
    }

    @Test void denseGradeWorkRemainsExactAcrossTheSparsePacketBoundary() {
        var sections = new ArrayList<LkjRouteGrades.Segment>();
        for (int i = 0; i < 500; i++) sections.add(slope(i, i + 1, i % 2 == 0 ? 10 : -10));
        var grades = new LkjRouteGrades(sections);
        var model = TrainGradeModel.lattice();
        var exact = grades.aheadComplete(0, 1, 500, model);
        assertEquals(500, exact.segments().size());
        assertEquals(0, exact.work(0, 500).orElseThrow(), EPS);
        var state = new LkjCurveState();
        state.configure(LkjCurveTest.vehicle(.4), route(0, 500, 1, null, LkjCurveTest.CONTEXT), grades, model);
        var input = LkjCurveIntegrationTest.roundTrip(state.snapshot(true));
        assertEquals(LkjCurve.POINT_COUNT, input.runtime().samples().size());
        assertEquals(state.pointZero(true).allowedSpeedKph(), input.runtime().samples().getFirst());
        assertEquals(state.view(true).points().stream().map(LkjCurve.Point::allowedSpeedKph).toList(),
                input.runtime().samples());
    }

    @Test void fractionalLargeCoordinatesShareExactWireEndpointsWithoutMaskingGaps() {
        double origin = 1e12 + .1, end = origin + 123.4567;
        var state = new LkjCurveState();
        state.configure(LkjCurveTest.vehicle(1), route(origin, end, 1, null, LkjCurveTest.CONTEXT),
                new LkjRouteGrades(List.of(slope(origin - 1, end, 10))), TrainGradeModel.lattice());
        var input = LkjCurveIntegrationTest.roundTrip(state.snapshot(true));
        assertEquals(end - origin, input.runtime().gradeProfile().segments().getLast().endMeters());
        assertEquals(state.view(true), new LkjCurveCalculators.Cache().view(input));
        var tinyGap = new LkjGradeProfile(List.of(c(0, 1, 0), c(1 + 1e-12, 2, 0)));
        assertTrue(tinyGap.work(0, 2).isEmpty());
    }

    @Test void networkRejectsOversizedGradeCountsBeforeReadingSegments() {
        var buffer = LkjCurveIntegrationTest.buffer();
        try {
            LkjCurveInput.writeRuntime(buffer, new LkjCurveInput.Runtime(120, 1, false, 0,
                    List.of(), new LkjGradeProfile(List.of())));
            buffer.writerIndex(buffer.writerIndex() - 1);
            buffer.writeVarInt(LkjGradeProfile.MAX_SEGMENTS + 1);
            assertThrows(IllegalArgumentException.class, () -> LkjCurveInput.readRuntime(buffer));
        } finally { buffer.release(); }
    }

    @Test void encodedRuntimeCarriesSparseSegmentsNotSamples() {
        var state = new LkjCurveState();
        state.configure(LkjCurveTest.vehicle(1), route(0, 500, 1, null, LkjCurveTest.CONTEXT),
                new LkjRouteGrades(List.of(slope(0, 100, 10), slope(100, 120, -30), slope(120, 500, 0))),
                TrainGradeModel.lattice());
        var sender = new LkjCurveSync.Sender();
        var first = LkjCurveIntegrationTest.buffer();
        var running = LkjCurveIntegrationTest.buffer();
        try {
            LkjCurveSync.write(first, sender.update(state.snapshot(true)));
            var update = sender.update(state.snapshot(true));
            LkjCurveSync.write(running, update);
            assertNull(update.initialization());
            assertEquals(3, update.runtime().gradeProfile().segments().size());
            assertEquals(state.snapshot(true), LkjCurveIntegrationTest.roundTrip(state.snapshot(true)));
            System.out.printf("Curve interval wire bytes: first=%d running=%d targets=1 segments=3 samples=129%n",
                    first.readableBytes(), running.readableBytes());
            assertTrue(running.readableBytes() < 200);
        } finally { first.release(); running.release(); }
    }
}
