package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.LkjVehicleData.SpeedReference.*;

import static org.junit.jupiter.api.Assertions.*;

import io.netty.buffer.Unpooled;

import cn.kycraft.lattice.create.content.train.drive.TrainGradeModel;

import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

class LkjCurveIntegrationTest {
    static LkjState configured() {
        var state = new LkjState();
        state.lkjCurve.configure(
                LkjCurveTest.vehicle(1),
                LkjCurveTest.route(List.of(new LkjCurve.Target("stop", 200, 0, true))),
                new LkjRouteGrades(List.of(new LkjRouteGrades.Segment(-100000, 100000, 0))),
                TrainGradeModel.create());
        return state;
    }

    static RegistryFriendlyByteBuf buffer() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
    }

    static LkjCurveInput roundTrip(LkjCurveInput input) {
        var buffer = buffer();
        try {
            LkjCurveSync.write(buffer, new LkjCurveSync.Sender().update(input));
            var result = new LkjCurveSync.Receiver().accept(LkjCurveSync.read(buffer));
            assertEquals(input, result);
            assertFalse(buffer.isReadable());
            return result;
        } finally {
            buffer.release();
        }
    }

    @Test
    void speedOnlySnapshotsReuseInputsAndClientCacheWhileChangedParametersInvalidateIt() {
        var state = configured();
        var session = new LkjSession();
        var cache = new LkjCurveCalculators.Cache();
        var stopped = LkjDisplayData.View.of(state, session, true, 0);
        var moving = LkjDisplayData.View.of(state, session, true, 110);
        assertSame(stopped.curve(), moving.curve());
        assertEquals(
                moving, LkjDisplayData.View.of(state, session, true, 110)); // Existing send guard.
        var first = cache.view(stopped.curve());
        assertSame(first, cache.view(roundTrip(moving.curve())));
        assertEquals(72, first.points().getFirst().allowedSpeedKph());
        state.lkjCurve.vehicleData = LkjCurveTest.vehicle(.5);
        var changed = cache.view(state.lkjCurve.snapshot(true));
        assertNotSame(first, changed);
        assertEquals(50, changed.points().getFirst().allowedSpeedKph());
        state.lkjCurve.route = LkjCurveTest.route(List.of());
        assertEquals(
                120,
                cache.view(state.lkjCurve.snapshot(true)).points().getFirst().allowedSpeedKph());
        state.lkjCurve.route =
                new LkjCurve.Route(
                        0, 40, List.of(), LkjVehicleData.BrakeMode.SERVICE, LkjCurveTest.CONTEXT);
        assertEquals(
                40,
                cache.view(state.lkjCurve.snapshot(true)).points().getFirst().allowedSpeedKph());
    }

    @Test
    void missingInputsAndDisconnectClearAnEarlierCurveOnBothSides() {
        var state = new LkjCurveState();
        state.selectGradeModel(TrainGradeModel.create());
        var cache = new LkjCurveCalculators.Cache();
        assertEquals(
                LkjCurve.Status.DISCONNECTED,
                cache.view(roundTrip(state.snapshot(false))).status());
        assertEquals(
                LkjCurve.Status.VEHICLE_UNCONFIGURED,
                cache.view(roundTrip(state.snapshot(true))).status());
        state.vehicleData = LkjCurveTest.vehicle(1);
        assertEquals(
                LkjCurve.Status.ROUTE_UNAVAILABLE,
                cache.view(roundTrip(state.snapshot(true))).status());
        state.route = LkjCurveTest.route(List.of());
        assertEquals(LkjCurve.Status.READY, cache.view(roundTrip(state.snapshot(true))).status());
        assertTrue(cache.view(roundTrip(state.snapshot(false))).points().isEmpty());
        assertTrue(state.view(false).points().isEmpty()); // Retained server API.
        state.route = null;
        assertTrue(cache.view(roundTrip(state.snapshot(true))).points().isEmpty());
        state.vehicleData = null;
        assertEquals(LkjCurve.Status.VEHICLE_UNCONFIGURED, state.snapshot(true).status());
    }

    @Test
    void cabSnapshotRoundTripsSparseTargetsAndReconstructsEveryPointAndSource() {
        var state = configured();
        var original =
                new LkjDisplayData.Snapshot(
                        9,
                        LkjDisplayData.View.of(state, new LkjSession(), true, 80),
                        new LkjCurveSync.Sender());
        var buffer = buffer();
        try {
            LkjDisplayData.write(buffer, original);
            var decoded = LkjDisplayData.read(buffer);
            assertEquals(original, decoded);
            assertEquals(1, decoded.curve().runtime().targets().size());
            var view =
                    new LkjCurveCalculators.Cache()
                            .view(decoded.resolve(new LkjCurveSync.Receiver()).curve());
            assertEquals(state.lkjCurve.view(true), view);
            assertEquals("stop", view.points().getFirst().sourceId());
            assertEquals(200, view.points().getFirst().targetDistanceMeters());
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void targetsUseRelativeDistancesAndMovementRemovalAndPassedTargetsKeepTheirSemantics() {
        var state = configured().lkjCurve;
        var cache = new LkjCurveCalculators.Cache();
        var targets =
                List.of(
                        new LkjCurve.Target("near", 1100, 60, true),
                        new LkjCurve.Target("far", 1200, 0, true),
                        new LkjCurve.Target("inactive", 1001, 0, false));
        state.route =
                new LkjCurve.Route(
                        1000, 120, targets, LkjVehicleData.BrakeMode.SERVICE, LkjCurveTest.CONTEXT);
        var input = roundTrip(state.snapshot(true));
        assertEquals(
                List.of(
                        new LkjCurveInput.TargetPoint("near", 100, 60, 0, false),
                        new LkjCurveInput.TargetPoint("far", 200, 0, 0, false)),
                input.runtime().targets());
        var first = cache.view(input);
        assertEquals(state.view(true), first);
        assertEquals(200, first.points().getFirst().targetDistanceMeters());
        assertEquals(
                200 - first.points().get(1).distanceAheadMeters(),
                first.points().get(1).targetDistanceMeters());
        state.route =
                new LkjCurve.Route(
                        1050, 120, targets, LkjVehicleData.BrakeMode.SERVICE, LkjCurveTest.CONTEXT);
        var moved = cache.view(roundTrip(state.snapshot(true)));
        assertNotEquals(first, moved);
        assertEquals(state.view(true), moved);
        state.route =
                new LkjCurve.Route(
                        1250, 120, targets, LkjVehicleData.BrakeMode.SERVICE, LkjCurveTest.CONTEXT);
        assertEquals(0, state.snapshot(true).runtime().targets().getLast().distanceAheadMeters());
        assertEquals(state.view(true), cache.view(roundTrip(state.snapshot(true))));
        state.route = LkjCurveTest.route(List.of());
        assertEquals(120, cache.view(state.snapshot(true)).points().getFirst().allowedSpeedKph());
    }

    @Test
    void contextModeBandsFrictionAndResponseReconstructTheServerCalculation() {
        var response =
                new LkjVehicleData.PolynomialResponse(
                        new LkjVehicleData.Polynomial(.3, .01, .001), MEAN);
        var service =
                new LkjVehicleData.Braking(
                        new LkjVehicleData.DirectBrake(
                                List.of(
                                        new LkjVehicleData.Band(0, LkjCurveTest.constant(.4)),
                                        new LkjVehicleData.Band(40, LkjCurveTest.constant(2)),
                                        new LkjVehicleData.Band(80, LkjCurveTest.constant(.8)))),
                        LkjCurve.Context::brakeFraction,
                        response,
                        START);
        var emergency =
                new LkjVehicleData.Braking(
                        new LkjVehicleData.FrictionBrake(
                                .5,
                                new LkjVehicleData.Polynomial(1, .1, 0),
                                new LkjVehicleData.Polynomial(1, .02, 0),
                                2),
                        c -> .8,
                        response,
                        MEAN);
        var vehicle =
                new LkjVehicleData(
                        "synthetic-transport",
                        120,
                        service,
                        emergency,
                        new LkjVehicleData.Polynomial(.1, .01, .001),
                        MEAN,
                        c -> c.uphillGradePermille() * .01);
        var state = configured().lkjCurve;
        state.vehicleData = vehicle;
        var cache = new LkjCurveCalculators.Cache();
        LkjCurveInput last = null;
        for (var mode : LkjVehicleData.BrakeMode.values()) {
            for (boolean withResponse : List.of(false, true)) {
                for (double grade : List.of(-10., 0., 10.)) {
                    state.route =
                            new LkjCurve.Route(
                                    1000,
                                    110.5,
                                    List.of(
                                            new LkjCurve.Target(
                                                    "near",
                                                    1200,
                                                    50.25,
                                                    true,
                                                    c -> c.uphillGradePermille() * .01),
                                            new LkjCurve.Target(
                                                    "far",
                                                    2200,
                                                    0,
                                                    true,
                                                    c -> c.uphillGradePermille() * .01)),
                                    mode,
                                    new LkjCurve.Context(10, 500, .7, grade, withResponse, 3));
                    var input = roundTrip(state.snapshot(true));
                    assertNotEquals(last, input);
                    assertEquals(state.view(true), cache.view(input));
                    last = input;
                }
            }
        }
    }

    @Test
    void arbitrarySpeedFunctionsAreExplicitlyUnavailableAndNeverSampledForTransport() {
        var calls = new AtomicInteger();
        var unsupported =
                new LkjVehicleData.Braking(
                        (s, t, c) -> {
                            calls.incrementAndGet();
                            return 1;
                        },
                        c -> 1,
                        (s, t, c) -> 2,
                        START);
        var state = configured().lkjCurve;
        state.vehicleData =
                new LkjVehicleData(
                        "lambda",
                        120,
                        unsupported,
                        unsupported,
                        LkjCurveTest.constant(0),
                        START,
                        c -> 0);
        assertEquals(LkjCurve.Status.DATA_UNSUPPORTED, roundTrip(state.snapshot(true)).status());
        assertEquals(
                0, calls.get()); // Network path must not calculate dense curves or probe lambdas.
        var responseLambda =
                new LkjVehicleData.Braking(
                        LkjCurveTest.braking(1, 2).deceleration(),
                        c -> 1,
                        (s, t, c) -> s * .1,
                        START);
        state.vehicleData =
                new LkjVehicleData(
                        "response-lambda",
                        120,
                        responseLambda,
                        responseLambda,
                        LkjCurveTest.constant(0),
                        START,
                        c -> 0);
        assertEquals(
                LkjCurve.Status.READY,
                state.snapshot(true).status()); // Response explicitly disabled.
        state.route =
                new LkjCurve.Route(
                        0,
                        120,
                        state.route.targets(),
                        LkjVehicleData.BrakeMode.SERVICE,
                        new LkjCurve.Context(10, 500, 1, 0, true, 0));
        assertEquals(LkjCurve.Status.DATA_UNSUPPORTED, state.snapshot(true).status());
        assertEquals(
                LkjCurve.Status.READY,
                state.view(true).status()); // Server API still supports lambdas.
    }

    @Test
    void unknownCalculatorConsumesItsWholePayloadAndClearsCacheThenRegistrationInvalidatesIt() {
        var state = configured().lkjCurve;
        var cache = new LkjCurveCalculators.Cache();
        var known = state.snapshot(true);
        assertEquals(LkjCurve.Status.READY, cache.view(known).status());
        var id = ResourceLocation.parse("kuayue:test_late_calculator");
        state.calculatorId = id;
        var unknown = state.snapshot(true);
        assertNotEquals(known, unknown);
        var buffer = buffer();
        try {
            LkjCurveSync.write(buffer, new LkjCurveSync.Sender().update(unknown));
            buffer.writeInt(0x12345678);
            var decoded = new LkjCurveSync.Receiver().accept(LkjCurveSync.read(buffer));
            assertEquals(unknown, decoded);
            assertEquals(0x12345678, buffer.readInt());
            var unavailable = cache.view(decoded);
            assertEquals(LkjCurve.Status.CALCULATOR_UNAVAILABLE, unavailable.status());
            assertTrue(unavailable.points().isEmpty());
            var calls = new AtomicInteger();
            LkjCurveCalculators.register(
                    id,
                    (configuration, runtime) -> {
                        calls.incrementAndGet();
                        return new LkjCurveCalculators.Cache()
                                .view(
                                        new LkjCurveInput(
                                                LkjCurve.Status.READY,
                                                known.configuration(),
                                                runtime));
                    });
            assertEquals(state.view(true), cache.view(decoded));
            assertEquals(1, calls.get());
            cache.view(roundTrip(decoded));
            assertEquals(1, calls.get());
            assertThrows(
                    IllegalArgumentException.class,
                    () -> LkjCurveCalculators.register(id, (c, r) -> state.view(true)));
        } finally {
            buffer.release();
        }
    }

    @Test
    void failingCalculatorAndInvalidContextRulesCannotLeaveStaleCurves() {
        var state = configured().lkjCurve;
        var cache = new LkjCurveCalculators.Cache();
        assertEquals(LkjCurve.Status.READY, cache.view(state.snapshot(true)).status());
        var id = ResourceLocation.parse("kuayue:test_failing_calculator");
        LkjCurveCalculators.register(
                id,
                (c, r) -> {
                    throw new IllegalArgumentException("synthetic failure");
                });
        state.calculatorId = id;
        assertEquals(LkjCurve.Status.DATA_UNSUPPORTED, cache.view(state.snapshot(true)).status());
        var braking = LkjCurveTest.braking(1, 2);
        state.vehicleData =
                new LkjVehicleData(
                        "invalid-grade",
                        120,
                        braking,
                        braking,
                        LkjCurveTest.constant(0),
                        START,
                        c -> Double.NaN);
        state.route =
                LkjCurveTest.route(
                        List.of(
                                new LkjCurve.Target(
                                        "invalid-grade", 200, 0, true, c -> Double.NaN)));
        assertEquals(LkjCurve.Status.DATA_UNSUPPORTED, state.snapshot(true).status());
    }

    @Test
    void boundedCountsAreRejectedBeforeAllocationAndNonfiniteTargetsAreRejected() {
        var input = configured().lkjCurve.snapshot(true);
        for (int count : List.of(-1, LkjCurveInput.MAX_BANDS + 1, Integer.MAX_VALUE)) {
            var buffer = buffer();
            try {
                buffer.writeResourceLocation(input.configuration().calculator());
                buffer.writeUtf("test");
                buffer.writeDouble(120);
                buffer.writeEnum(LkjVehicleData.BrakeMode.SERVICE);
                buffer.writeByte(0);
                buffer.writeVarInt(count);
                assertThrows(
                        IllegalArgumentException.class,
                        () -> LkjCurveInput.readConfiguration(buffer));
            } finally {
                buffer.release();
            }
        }
        var empty = new LkjCurveInput.Runtime(120, 1, false, 0, List.of());
        var buffer = buffer();
        try {
            LkjCurveInput.writeRuntime(buffer, empty);
            buffer.setByte(buffer.writerIndex() - 2, LkjCurve.MAX_TARGETS + 1);
            assertThrows(IllegalArgumentException.class, () -> LkjCurveInput.readRuntime(buffer));
        } finally {
            buffer.release();
        }
        assertThrows(
                IllegalArgumentException.class,
                () -> new LkjCurveInput.TargetPoint("bad", Double.NaN, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new LkjCurveInput.TargetPoint("bad", -1, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new LkjCurveInput.TargetPoint("bad", 1, 0, Double.NaN));
    }

    @Test
    void sparseWireSizeIsMeasuredAgainstThePreviousDenseEncoding() {
        var state = configured().lkjCurve;
        var sparse = buffer();
        var dense = buffer();
        try {
            LkjCurveSync.write(sparse, new LkjCurveSync.Sender().update(state.snapshot(true)));
            var view = state.view(true);
            // Exactly the previous v4 curve segment, including status/count/source metadata.
            dense.writeEnum(view.status());
            dense.writeVarInt(view.points().size());
            for (var point : view.points()) {
                dense.writeDouble(point.distanceAheadMeters());
                dense.writeDouble(point.allowedSpeedKph());
                dense.writeEnum(point.source());
                dense.writeUtf(point.sourceId(), 64);
                dense.writeDouble(point.targetDistanceMeters());
            }
            System.out.printf(
                    "Curve wire bytes: v4 dense=%d, v7 initial=%d, targets=%d, samples=%d%n",
                    dense.readableBytes(),
                    sparse.readableBytes(),
                    state.snapshot(true).runtime().targets().size(),
                    view.points().size());
            assertTrue(sparse.readableBytes() < dense.readableBytes() / 10);
        } finally {
            sparse.release();
            dense.release();
        }
    }

    @Test
    void upstreamTargetsAreImmutableAndMustHaveUniqueIds() {
        var targets = new java.util.ArrayList<LkjCurve.Target>();
        targets.add(new LkjCurve.Target("stop", 200, 0, true));
        var route = LkjCurveTest.route(targets);
        targets.clear();
        assertEquals(1, route.targets().size());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        LkjCurveTest.route(
                                List.of(
                                        new LkjCurve.Target("same", 200, 0, true),
                                        new LkjCurve.Target("same", 300, 0, true))));
        var input = configured().lkjCurve.snapshot(true);
        assertThrows(UnsupportedOperationException.class, () -> input.runtime().targets().clear());
    }
}
