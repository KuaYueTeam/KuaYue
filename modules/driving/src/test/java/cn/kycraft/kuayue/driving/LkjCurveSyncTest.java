package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.LkjVehicleData.SpeedReference.START;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.resources.ResourceLocation;

import org.junit.jupiter.api.Test;

import java.util.List;

class LkjCurveSyncTest {
    static LkjCurveSync.Update roundTrip(LkjCurveSync.Update update) {
        var buffer = LkjCurveIntegrationTest.buffer();
        try {
            LkjCurveSync.write(buffer, update);
            var decoded = LkjCurveSync.read(buffer);
            assertEquals(update, decoded);
            assertFalse(buffer.isReadable());
            return decoded;
        } finally {
            buffer.release();
        }
    }

    static LkjCurve.Route routeAt(double position, LkjCurve.Route route) {
        return new LkjCurve.Route(
                position,
                route.lineSpeedKph(),
                route.targets(),
                route.brakeMode(),
                route.context());
    }

    @Test
    void everyTargetUsesItsOwnGradeRuleAndClientMatchesTheIndependentServerEnvelope() {
        var state = LkjCurveIntegrationTest.configured().lkjCurve;
        var context = new LkjCurve.Context(10, 500, 1, 10, false, 0);
        var first =
                new LkjCurve.Target(
                        "first", 1200, 0, true, c -> .5 + c.uphillGradePermille() * .02);
        var second = new LkjCurve.Target("second", 1200, 0, true, c -> -.5);
        state.route =
                new LkjCurve.Route(
                        1000,
                        120,
                        List.of(first, second),
                        LkjVehicleData.BrakeMode.SERVICE,
                        context);
        var sender = new LkjCurveSync.Sender();
        var receiver = new LkjCurveSync.Receiver();
        var cache = new LkjCurveCalculators.Cache();
        var input = receiver.accept(roundTrip(sender.update(state.snapshot(true))));
        assertEquals(.7, input.runtime().targets().getFirst().gradeDeceleration(), 1e-9);
        assertEquals(-.5, input.runtime().targets().getLast().gradeDeceleration());
        var calculated = cache.view(input);
        assertEquals(state.view(true), calculated);
        assertEquals(50, calculated.points().getFirst().allowedSpeedKph());
        assertEquals("second", calculated.points().getFirst().sourceId());
        for (var point : calculated.points()) {
            double firstLimit =
                    LkjCurve.at(
                                    state.vehicleData,
                                    new LkjCurve.Route(
                                            1000,
                                            120,
                                            List.of(first),
                                            LkjVehicleData.BrakeMode.SERVICE,
                                            context),
                                    point.distanceAheadMeters())
                            .allowedSpeedKph();
            double secondLimit =
                    LkjCurve.at(
                                    state.vehicleData,
                                    new LkjCurve.Route(
                                            1000,
                                            120,
                                            List.of(second),
                                            LkjVehicleData.BrakeMode.SERVICE,
                                            context),
                                    point.distanceAheadMeters())
                            .allowedSpeedKph();
            assertEquals(Math.min(firstLimit, secondLimit), point.allowedSpeedKph());
        }
        // Replacing only the second target's grade changes which target binds, without new init.
        var improvedSecond = new LkjCurve.Target("second", 1200, 0, true, c -> .8);
        state.route =
                new LkjCurve.Route(
                        1000,
                        120,
                        List.of(first, improvedSecond),
                        LkjVehicleData.BrakeMode.SERVICE,
                        context);
        var update = sender.update(state.snapshot(true));
        assertNull(update.initialization());
        var improved = cache.view(receiver.accept(roundTrip(update)));
        assertEquals(state.view(true), improved);
        assertEquals("first", improved.points().getFirst().sourceId());
        assertTrue(
                improved.points().getFirst().allowedSpeedKph()
                        > calculated.points().getFirst().allowedSpeedKph());
        // Four-argument legacy targets still use the vehicle's current context rule.
        assertEquals(
                0,
                LkjCurveIntegrationTest.configured()
                        .lkjCurve
                        .snapshot(true)
                        .runtime()
                        .targets()
                        .getFirst()
                        .gradeDeceleration());
    }

    @Test
    void firstPacketInitializesAndContinuousMovementSendsOnlyRuntime() {
        var state = LkjCurveIntegrationTest.configured();
        var sender = new LkjCurveSync.Sender();
        var receiver = new LkjCurveSync.Receiver();
        var session = new LkjSession();
        var cir = new CirSession();
        var initialView = LkjDisplayData.View.of(state, session, true, 80);
        var first = new LkjDisplayData.Snapshot(9, initialView, sender);
        assertNotNull(first.curve().initialization());
        assertEquals(initialView, first.resolve(receiver));
        // The logical View is unchanged after initialization: existing equals gate skips sending.
        assertEquals(initialView, LkjDisplayData.View.of(state, session, true, 80));
        for (int position = 1; position <= 3; position++) {
            state.lkjCurve.route = routeAt(position, state.lkjCurve.route);
            var view = LkjDisplayData.View.of(state, session, true, 80);
            assertNotEquals(initialView, view);
            var packet = new LkjDisplayData.Snapshot(9, view, sender);
            assertNull(packet.curve().initialization());
            var buffer = LkjCurveIntegrationTest.buffer();
            try {
                LkjDisplayData.write(buffer, packet);
                var decoded = LkjDisplayData.read(buffer);
                assertEquals(packet, decoded);
                assertEquals(view, decoded.resolve(receiver));
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void contextCorrectionGradeResponseAndDistanceStayDynamicWithoutNewInitialization() {
        var state = LkjCurveIntegrationTest.configured().lkjCurve;
        var base = LkjCurveTest.braking(1, 2);
        var braking =
                new LkjVehicleData.Braking(
                        base.deceleration(),
                        LkjCurve.Context::brakeFraction,
                        base.responseTime(),
                        START);
        state.vehicleData =
                new LkjVehicleData(
                        "context",
                        120,
                        braking,
                        braking,
                        LkjCurveTest.constant(0),
                        START,
                        c -> c.uphillGradePermille() * .01);
        var targets =
                List.of(
                        new LkjCurve.Target(
                                "default", 500, 0, true, c -> c.uphillGradePermille() * .01),
                        new LkjCurve.Target(
                                "override", 600, 0, true, c -> c.uphillGradePermille() * .02));
        state.route =
                new LkjCurve.Route(
                        0,
                        120,
                        targets,
                        LkjVehicleData.BrakeMode.SERVICE,
                        new LkjCurve.Context(10, 500, .7, 10, false, 0));
        var sender = new LkjCurveSync.Sender();
        var receiver = new LkjCurveSync.Receiver();
        var first = sender.update(state.snapshot(true));
        assertNotNull(first.initialization().response()); // Descriptor retained while disabled.
        receiver.accept(roundTrip(first));
        state.route =
                new LkjCurve.Route(
                        0,
                        110,
                        targets,
                        LkjVehicleData.BrakeMode.SERVICE,
                        new LkjCurve.Context(12, 600, .9, -10, true, 7));
        var update = sender.update(state.snapshot(true));
        assertNull(update.initialization());
        assertEquals(.9, update.runtime().correction());
        assertEquals(-.1, update.runtime().targets().getFirst().gradeDeceleration());
        assertEquals(-.2, update.runtime().targets().getLast().gradeDeceleration());
        assertTrue(update.runtime().includeResponse());
        assertEquals(7, update.runtime().additionalDistanceMeters());
        var cache = new LkjCurveCalculators.Cache();
        assertEquals(state.view(true), cache.view(receiver.accept(roundTrip(update))));
    }

    @Test
    void vehicleModeAndCalculatorChangesReplaceInitializationAtomically() {
        var state = LkjCurveIntegrationTest.configured().lkjCurve;
        var sender = new LkjCurveSync.Sender();
        var receiver = new LkjCurveSync.Receiver();
        var cache = new LkjCurveCalculators.Cache();
        var first = sender.update(state.snapshot(true));
        assertEquals(
                72,
                cache.view(receiver.accept(roundTrip(first)))
                        .points()
                        .getFirst()
                        .allowedSpeedKph());
        var replacement = LkjCurveTest.vehicle(.5);
        state.vehicleData =
                new LkjVehicleData(
                        "different-vehicle",
                        replacement.maximumSpeedKph(),
                        replacement.service(),
                        replacement.emergency(),
                        replacement.resistance(),
                        replacement.resistanceSpeed(),
                        replacement.gradeDeceleration());
        var vehicle = sender.update(state.snapshot(true));
        assertNotNull(vehicle.initialization());
        assertNotEquals(first.initialization().modelId(), vehicle.initialization().modelId());
        assertEquals(
                50,
                cache.view(receiver.accept(roundTrip(vehicle)))
                        .points()
                        .getFirst()
                        .allowedSpeedKph());
        state.route =
                new LkjCurve.Route(
                        0,
                        120,
                        state.route.targets(),
                        LkjVehicleData.BrakeMode.EMERGENCY,
                        state.route.context());
        var mode = sender.update(state.snapshot(true));
        assertNotNull(mode.initialization());
        assertEquals(LkjVehicleData.BrakeMode.EMERGENCY, mode.initialization().mode());
        assertEquals(
                72,
                cache.view(receiver.accept(roundTrip(mode))).points().getFirst().allowedSpeedKph());
        state.calculatorId = ResourceLocation.parse("kuayue:unknown_replacement");
        var calculator = sender.update(state.snapshot(true));
        assertNotNull(calculator.initialization());
        assertEquals(
                LkjCurve.Status.CALCULATOR_UNAVAILABLE,
                cache.view(receiver.accept(roundTrip(calculator))).status());
        // Direct overwrite, with no configuration version or matching requirement.
        assertEquals(
                72,
                cache.view(receiver.accept(roundTrip(first)))
                        .points()
                        .getFirst()
                        .allowedSpeedKph());
    }

    @Test
    void missingInitializationNewMenusAndDisconnectCannotReusePreviousConfiguration() {
        var state = LkjCurveIntegrationTest.configured().lkjCurve;
        var sender = new LkjCurveSync.Sender();
        var receiver = new LkjCurveSync.Receiver();
        var first = sender.update(state.snapshot(true));
        assertEquals(LkjCurve.Status.READY, receiver.accept(roundTrip(first)).status());
        var running = sender.update(state.snapshot(true));
        assertNull(running.initialization());
        assertEquals(
                LkjCurve.Status.CONFIGURATION_UNAVAILABLE,
                new LkjCurveSync.Receiver().accept(roundTrip(running)).status()); // Different menu.
        var disconnected = sender.update(state.snapshot(false));
        assertEquals(
                LkjCurve.Status.DISCONNECTED, receiver.accept(roundTrip(disconnected)).status());
        assertEquals(
                LkjCurve.Status.CONFIGURATION_UNAVAILABLE,
                receiver.accept(roundTrip(running)).status());
        var reconnected = sender.update(state.snapshot(true));
        assertNotNull(reconnected.initialization());
        assertEquals(LkjCurve.Status.READY, receiver.accept(roundTrip(reconnected)).status());
        state.route = null;
        assertEquals(
                LkjCurve.Status.ROUTE_UNAVAILABLE,
                receiver.accept(roundTrip(sender.update(state.snapshot(true)))).status());
        assertEquals(
                LkjCurve.Status.CONFIGURATION_UNAVAILABLE,
                receiver.accept(roundTrip(running)).status());
        assertNotNull(
                new LkjCurveSync.Sender()
                        .update(LkjCurveIntegrationTest.configured().lkjCurve.snapshot(true))
                        .initialization());
    }

    @Test
    void configurationCannotSilentlyEnableAnUnsupportedResponse() {
        var input = LkjCurveIntegrationTest.configured().lkjCurve.snapshot(true);
        var config = input.configuration();
        var unsupported =
                new LkjCurveInput.Configuration(
                        config.calculator(),
                        config.modelId(),
                        config.maximumSpeedKph(),
                        config.mode(),
                        config.deceleration(),
                        config.resistance(),
                        config.resistanceSpeed(),
                        null,
                        config.responseSpeed());
        var runtime =
                new LkjCurveInput.Runtime(
                        120, 1, true, 0, input.runtime().targets(), input.runtime().gradeProfile());
        var receiver = new LkjCurveSync.Receiver();
        assertEquals(
                LkjCurve.Status.DATA_UNSUPPORTED,
                receiver.accept(
                                roundTrip(
                                        new LkjCurveSync.Update(
                                                LkjCurve.Status.READY, unsupported, runtime)))
                        .status());
        assertEquals(
                LkjCurve.Status.CONFIGURATION_UNAVAILABLE,
                receiver.accept(
                                new LkjCurveSync.Update(
                                        LkjCurve.Status.READY, null, input.runtime()))
                        .status());
    }

    @Test
    void measuredFirstAndRunningCurveSegmentsExcludeRepeatedVehicleParameters() {
        var state = LkjCurveIntegrationTest.configured().lkjCurve;
        var sender = new LkjCurveSync.Sender();
        var first = LkjCurveIntegrationTest.buffer();
        var running = LkjCurveIntegrationTest.buffer();
        try {
            LkjCurveSync.write(first, sender.update(state.snapshot(true)));
            state.route = routeAt(1, state.route);
            var update = sender.update(state.snapshot(true));
            assertNull(update.initialization());
            LkjCurveSync.write(running, update);
            System.out.printf(
                    "Curve wire bytes v7: initialization=%d, running=%d, targets=1%n",
                    first.readableBytes(), running.readableBytes());
            assertTrue(running.readableBytes() < first.readableBytes() / 2);
        } finally {
            first.release();
            running.release();
        }
    }
}
