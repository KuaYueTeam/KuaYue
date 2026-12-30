package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.LkjVehicleData.BrakeMode.*;
import static cn.kycraft.kuayue.driving.LkjVehicleData.SpeedReference.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Entirely synthetic fixtures: these numbers do not describe an LKJ or a real train. */
class LkjCurveTest {
    static final LkjCurve.Context CONTEXT = new LkjCurve.Context(10, 500, 1, 0, false, 0);

    static LkjVehicleData.Polynomial constant(double value) {
        return new LkjVehicleData.Polynomial(value, 0, 0);
    }

    static LkjVehicleData.Braking braking(double deceleration, double responseSeconds) {
        return new LkjVehicleData.Braking(
                new LkjVehicleData.DirectBrake(List.of(new LkjVehicleData.Band(0, constant(deceleration)))),
                context -> 1, new LkjVehicleData.PolynomialResponse(constant(responseSeconds), START), START);
    }

    static LkjVehicleData vehicle(double deceleration) {
        return new LkjVehicleData("synthetic-test-only", 120, braking(deceleration, 2),
                braking(deceleration * 2, .5), constant(0), START, context -> 0);
    }

    static LkjCurve.Route route(List<LkjCurve.Target> targets) {
        return new LkjCurve.Route(0, 120, targets, SERVICE, CONTEXT);
    }

    @Test
    void distanceUsesExplicitUnitsAndSeparatesServiceEmergencyAndResponse() {
        var withResponse = new LkjCurve.Context(10, 500, 1, 0, true, 7);
        var withoutResponse = new LkjCurve.Context(10, 500, 1, 0, false, 7);
        // 72 -> 36 km/h is 20 -> 10 m/s: (400 - 100) / (2 * 1) = 150 m.
        assertEquals(197, LkjCurve.requiredDistanceMeters(vehicle(1), SERVICE, withResponse, 72, 36), 1e-9);
        assertEquals(92, LkjCurve.requiredDistanceMeters(vehicle(1), EMERGENCY, withResponse, 72, 36), 1e-9);
        assertEquals(157, LkjCurve.requiredDistanceMeters(vehicle(1), SERVICE, withoutResponse, 72, 36), 1e-9);
        assertEquals(0, LkjCurve.requiredDistanceMeters(vehicle(1), SERVICE, withResponse, 36, 36));
        assertEquals(0, LkjCurve.requiredDistanceMeters(vehicle(1), SERVICE, withResponse, 20, 36));
    }

    @Test
    void startingBandIsSelectedOnceIncludingItsLowerBoundary() {
        var bands = new LkjVehicleData.DirectBrake(List.of(
                new LkjVehicleData.Band(0, constant(1)),
                new LkjVehicleData.Band(72, new LkjVehicleData.Polynomial(.5, .05, 0))));
        var characteristics = new LkjVehicleData.Braking(bands, c -> 1, (s, t, c) -> 0, START);
        var data = new LkjVehicleData("synthetic-bands", 120, characteristics, braking(3, 0),
                constant(0), START, c -> 0);
        // Starting at 30 m/s selects a=2 for the entire 30 -> 10 calculation.
        assertEquals(200, LkjCurve.requiredDistanceMeters(data, SERVICE, CONTEXT, 108, 36), 1e-9);
        assertEquals(100, LkjCurve.requiredDistanceMeters(data, SERVICE, CONTEXT, 72, 36), 1e-9);
        double below = 71.999 / 3.6;
        assertEquals((below * below - 100) / 2,
                LkjCurve.requiredDistanceMeters(data, SERVICE, CONTEXT, 71.999, 36), 1e-9);
    }

    @Test
    void frictionAndResistanceKeepMeanAndStartingSpeedsDistinct() {
        var friction = new LkjVehicleData.FrictionBrake(.5,
                new LkjVehicleData.Polynomial(1, .1, 0),
                new LkjVehicleData.Polynomial(1, .02, 0), 2);
        var characteristics = new LkjVehicleData.Braking(friction, c -> .8, (s, t, c) -> 0, START);
        var data = new LkjVehicleData("synthetic-friction", 120, characteristics, braking(3, 0),
                new LkjVehicleData.Polynomial(.1, .01, .001), MEAN,
                c -> c.uphillGradePermille() * .01);
        var context = new LkjCurve.Context(10, 500, 1, 10, false, 0);
        // Mean=15, start=20. Brake=.5*2.5*1.4*2*.8=2.8; resistance=.475; grade=.1.
        assertEquals(300 / (2 * (2.8 + .475 + .1)),
                LkjCurve.requiredDistanceMeters(data, SERVICE, context, 72, 36), 1e-9);
    }

    @Test
    void formationBrakeStateAndGradeAreAvailableToVehicleRules() {
        var characteristics = new LkjVehicleData.Braking(
                (s, t, c) -> 2, LkjCurve.Context::brakeFraction,
                (s, t, c) -> c.carCount() * .1 + c.massTonnes() / 1000 + c.uphillGradePermille() * .01, MEAN);
        var data = new LkjVehicleData("synthetic-context", 120, characteristics, braking(3, 0),
                constant(0), START, c -> 0);
        var context = new LkjCurve.Context(10, 500, .5, 10, true, 0);
        assertEquals(150 + 15 * 1.6,
                LkjCurve.requiredDistanceMeters(data, SERVICE, context, 72, 36), 1e-9);
    }

    @Test
    void inverseAcceptsEqualDistanceAndReusesTheCompleteForwardCalculation() {
        var context = new LkjCurve.Context(10, 500, 1, 0, true, 7);
        assertEquals(72, LkjCurve.allowedSpeedKph(vehicle(1), SERVICE, context, 36, 197, 120));
        assertEquals(71, LkjCurve.allowedSpeedKph(vehicle(1), SERVICE, context, 36, 196.999, 120));
        assertEquals(36.25, LkjCurve.allowedSpeedKph(vehicle(1), SERVICE, context, 36.25, 0, 120));
        assertEquals(30.25, LkjCurve.allowedSpeedKph(vehicle(1), SERVICE, context, 36.25, 0, 30.25));
        assertEquals(90.5, LkjCurve.allowedSpeedKph(vehicle(1), SERVICE, context, 0, 10000, 90.5));
        for (int meters = 0; meters < 1000; meters += 13) {
            double allowed = LkjCurve.allowedSpeedKph(vehicle(1), SERVICE, context, 36, meters, 120);
            assertTrue(LkjCurve.requiredDistanceMeters(vehicle(1), SERVICE, context, allowed, 36) <= meters);
            if (allowed < 120)
                assertTrue(LkjCurve.requiredDistanceMeters(vehicle(1), SERVICE, context, allowed + 1, 36) > meters);
        }
    }

    @Test
    void descendingSearchDoesNotAssumeMonotonicDistancesAcrossBands() {
        var discontinuous = new LkjVehicleData.Braking(new LkjVehicleData.DirectBrake(List.of(
                new LkjVehicleData.Band(0, constant(1)), new LkjVehicleData.Band(72, constant(10)))),
                c -> 1, (s, t, c) -> 0, START);
        var data = new LkjVehicleData("synthetic-discontinuity", 120, discontinuous, braking(3, 0),
                constant(0), START, c -> 0);
        assertEquals(72, LkjCurve.allowedSpeedKph(data, SERVICE, CONTEXT, 0, 20, 80));
        assertEquals(22, LkjCurve.allowedSpeedKph(data, SERVICE, CONTEXT, 0, 19, 80));
    }

    @Test
    void weakerBrakingResponseAndDownhillEachIncreaseTheRequiredDistance() {
        assertTrue(LkjCurve.requiredDistanceMeters(vehicle(.5), SERVICE, CONTEXT, 72, 0)
                > LkjCurve.requiredDistanceMeters(vehicle(1), SERVICE, CONTEXT, 72, 0));
        var gradeData = new LkjVehicleData("synthetic-grade", 120, braking(1, 0), braking(2, 0),
                constant(0), START, c -> c.uphillGradePermille() * .01);
        var downhill = new LkjCurve.Context(10, 500, 1, -10, false, 0);
        assertTrue(LkjCurve.requiredDistanceMeters(gradeData, SERVICE, downhill, 72, 0)
                > LkjCurve.requiredDistanceMeters(gradeData, SERVICE, CONTEXT, 72, 0));
    }

    @Test
    void multipleTargetsShareTheRouteAxisAndFartherTargetCanBindFirst() {
        var near = new LkjCurve.Target("near", 1100, 60, true);
        var far = new LkjCurve.Target("far", 1200, 0, true);
        var route = new LkjCurve.Route(1000, 120, List.of(near, far), SERVICE, CONTEXT);
        var point = LkjCurve.at(vehicle(1), route, 0);
        assertEquals(72, point.allowedSpeedKph());
        assertEquals("far", point.sourceId());
        assertEquals(200, point.targetDistanceMeters());
        assertEquals(0, LkjCurve.at(vehicle(1), route, 200).allowedSpeedKph());
        assertEquals(0, LkjCurve.at(vehicle(1), route, 250).allowedSpeedKph());
        var removed = new LkjCurve.Route(1000, 120,
                List.of(near, new LkjCurve.Target("far", 1200, 0, false)), SERVICE, CONTEXT);
        assertEquals("near", LkjCurve.at(vehicle(1), removed, 0).sourceId());
        assertEquals(78, LkjCurve.at(vehicle(1), removed, 0).allowedSpeedKph());
        var reordered = new LkjCurve.Route(1000, 120, List.of(far, near), SERVICE, CONTEXT);
        assertEquals(LkjCurve.calculate(vehicle(1), route), LkjCurve.calculate(vehicle(1), reordered));
    }

    @Test
    void lineAndVehicleLimitsRemainEvenWithNoActiveTargets() {
        assertEquals(120, LkjCurve.at(vehicle(1), route(List.of()), 0).allowedSpeedKph());
        assertEquals(LkjCurve.Source.VEHICLE, LkjCurve.at(vehicle(1), route(List.of()), 0).source());
        var line = new LkjCurve.Route(0, 50.5, List.of(), SERVICE, CONTEXT);
        assertEquals(50.5, LkjCurve.at(vehicle(1), line, 0).allowedSpeedKph());
        assertEquals(LkjCurve.Source.LINE, LkjCurve.at(vehicle(1), line, 0).source());
        var view = LkjCurve.calculate(vehicle(1), line);
        assertEquals(0, view.points().getFirst().distanceAheadMeters());
        assertEquals(2000, view.points().getLast().distanceAheadMeters());
        assertEquals(LkjCurve.POINT_COUNT, view.points().size());
        assertThrows(UnsupportedOperationException.class, () -> view.points().clear());
    }

    @Test
    void wholeCurveMatchesIndependentInversionsAcrossDiscontinuitiesAndTargetChanges() {
        var discontinuous = new LkjVehicleData.Braking(new LkjVehicleData.DirectBrake(List.of(
                new LkjVehicleData.Band(0, constant(.4)),
                new LkjVehicleData.Band(40, constant(2)),
                new LkjVehicleData.Band(80, constant(.8)))), c -> 1, (s, t, c) -> 2, START);
        var data = new LkjVehicleData("synthetic-grid", 120, discontinuous, braking(3, 0),
                constant(.1), START, c -> 0);
        var route = new LkjCurve.Route(1000, 110.5, List.of(
                new LkjCurve.Target("near", 1200, 50.25, true),
                new LkjCurve.Target("far", 2200, 0, true)), SERVICE,
                new LkjCurve.Context(10, 500, 1, 0, true, 3));
        double previous = Double.POSITIVE_INFINITY;
        for (var point : LkjCurve.calculate(data, route).points()) {
            assertEquals(LkjCurve.at(data, route, point.distanceAheadMeters()), point);
            assertTrue(point.allowedSpeedKph() <= previous);
            previous = point.allowedSpeedKph();
        }
    }

    @Test
    void invalidDataCannotProduceNaNOrNegativeBrakingDistance() {
        assertEquals(Double.POSITIVE_INFINITY, LkjCurve.requiredDistanceMeters(vehicle(0), SERVICE, CONTEXT, 72, 0));
        assertEquals(Double.POSITIVE_INFINITY, LkjCurve.requiredDistanceMeters(vehicle(-1), SERVICE, CONTEXT, 72, 0));
        var characteristics = new LkjVehicleData.Braking((s, t, c) -> Double.NaN,
                c -> 1, (s, t, c) -> 0, START);
        var data = new LkjVehicleData("synthetic-invalid", 120, characteristics, braking(1, 0),
                constant(0), START, c -> 0);
        assertEquals(Double.POSITIVE_INFINITY, LkjCurve.requiredDistanceMeters(data, SERVICE, CONTEXT, 72, 0));
        assertEquals(0, LkjCurve.allowedSpeedKph(data, SERVICE, CONTEXT, 0, 1000, 120));
        assertThrows(IllegalArgumentException.class, () -> LkjCurve.requiredDistanceMeters(vehicle(1), SERVICE, CONTEXT, Double.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> LkjCurve.allowedSpeedKph(vehicle(1), SERVICE, CONTEXT, 0, -1, 120));
        assertThrows(IllegalArgumentException.class, () -> new LkjCurve.Target("bad", 0, Double.POSITIVE_INFINITY, true));
        assertThrows(IllegalArgumentException.class, () -> new LkjVehicleData.DirectBrake(List.of(
                new LkjVehicleData.Band(0, constant(1)), new LkjVehicleData.Band(0, constant(2)))));
    }

    @Test
    void constantDecelerationReachesKnownSpeedsBeforeAndAtStop() {
        var route = route(List.of(new LkjCurve.Target("stop",200,0,true)));
        // At 1 m/s², 200 m permits 20 m/s and 50 m permits 10 m/s.
        assertEquals(72,LkjCurve.at(vehicle(1),route,0).allowedSpeedKph(),.01);
        assertEquals(36,LkjCurve.at(vehicle(1),route,150).allowedSpeedKph(),.01);
        assertEquals(0,LkjCurve.at(vehicle(1),route,200).allowedSpeedKph(),.01);
    }
}
