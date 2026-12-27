package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.LkjBrakeControl.Stage.*;
import static cn.kycraft.kuayue.driving.LkjHostEvents.Action.RELEASE_BRAKE;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.drive.TrainGradeModel;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents;

import org.junit.jupiter.api.Test;

import java.util.*;

class LkjBrakeControlTest {
    @Test
    void emergencyStopDropsTheBrakeButLeavesPowerOffUntilTheDriverReturnsToZero()
            throws Exception {
        var rig = LkjTrackCodeTest.station(80, 0);
        var cab = rig.circuit.registerCab(rig.location, rig.a, "cab");
        rig.circuit.selectCab(rig.location, rig.a);
        var handles = new CabState();
        handles.control(1, 0);
        handles.control(0, 5);
        cab.submit(handles.input());
        LkjTrackCodeTest.code(rig, "H", 12);
        assertTrue(rig.circuit.resolution().emergency());
        LkjTrackCodeTest.code(rig, "H", 0);
        assertEquals(LkjMonitorHost.CLEAR, rig.host.output());
        assertFalse(rig.circuit.resolution().emergency());
        assertEquals(0, rig.circuit.resolution().command().brakeD());
        assertTrue(rig.circuit.tractionResetRequired());
        assertEquals(0, rig.circuit.resolution().command().traction());
        assertEquals(5, handles.power);
        rig.circuit.resetEmergency(rig.location);
        LkjTrackCodeTest.code(rig, "L", 0);
        assertTrue(rig.circuit.resolution().tractionBlocked());
        handles.control(0, 0);
        cab.submit(handles.input());
        LkjTrackCodeTest.code(rig, "L", 0);
        assertFalse(rig.circuit.tractionResetRequired());
        assertEquals(0, rig.circuit.resolution().command().traction());
        handles.control(0, 5);
        cab.submit(handles.input());
        LkjTrackCodeTest.code(rig, "L", 0);
        assertEquals(5 / 8d, rig.circuit.resolution().command().traction());
    }

    @Test
    void supervisionCutsOnlyTheCircuitOutputAndReleaseUsesCurrentHandles() throws Exception {
        var rig = LkjTrackCodeTest.station(80, 0);
        var cab = rig.circuit.registerCab(rig.location, rig.a, "cab");
        rig.circuit.selectCab(rig.location, rig.a);
        var handles = new CabState();
        handles.control(1, 0);
        handles.control(0, 5);
        cab.submit(handles.input());
        rig.cycle(70 / 3.6);
        assertEquals(5 / 8d, rig.circuit.resolution().command().traction());
        rig.cycle(78 / 3.6);
        assertEquals(0, rig.circuit.resolution().command().traction());
        assertEquals(5, handles.power);
        rig.cycle(80 / 3.6);
        assertEquals(1, rig.circuit.resolution().command().brakeD());
        assertEquals(0, handles.brakeD);
        // Move the driver's handles under supervision. Never replay their old values.
        handles.control(0, 0);
        handles.control(3, 2);
        cab.submit(handles.input());
        rig.request(rig.displayA, RELEASE_BRAKE, List.of(), 0);
        rig.cycle(70 / 3.6);
        assertTrue(rig.results.getLast().accepted());
        var released = rig.circuit.resolution().command();
        assertEquals(0, released.traction());
        assertEquals(2 / 8d, released.brakeD());
        assertEquals(2, handles.brakeD);
        assertEquals(LkjMonitorHost.CLEAR, rig.host.output());
    }

    @Test
    void unloadOnlyWithHysteresisThenHoldServiceUntilAuthorizedCurrentSample() throws Exception {
        var rig = LkjTrackCodeTest.station(80, 0);
        var views = new ArrayList<LkjRouteView>();
        rig.displayA.subscribe(
                LkjHostEvents.STATE,
                rig.host.id(),
                msg -> views.add(LkjRouteProjection.of(msg.payload(), rig.a)));
        rig.cycle(78 / 3.6);
        assertEquals(new LkjBrakeLights(true, false, false), views.getLast().brakes());
        assertTrue(rig.circuit.resolution().tractionBlocked());
        assertEquals(0, rig.circuit.resolution().command().brakeD());
        rig.cycle(77.5 / 3.6);
        assertTrue(rig.host.output().tractionBlocked());
        rig.cycle(77 / 3.6);
        assertFalse(rig.circuit.resolution().tractionBlocked());

        rig.cycle(80 / 3.6);
        assertEquals(new LkjBrakeLights(true, true, false), views.getLast().brakes());
        assertEquals(1, rig.circuit.resolution().command().brakeD());
        rig.request(rig.displayA, RELEASE_BRAKE, List.of(), 0);
        rig.cycle(76 / 3.6);
        assertFalse(rig.results.getLast().accepted());
        rig.cycle(75 / 3.6);
        var buf = LkjCurveIntegrationTest.buffer();
        views.getLast().write(buf);
        assertEquals(new LkjBrakeLights(true, true, false, true), LkjRouteView.read(buf).brakes());
        assertFalse(buf.isReadable());
        buf.release();

        rig.request(rig.displayB, RELEASE_BRAKE, List.of(), 0);
        rig.cycle(74 / 3.6);
        assertEquals(1, rig.circuit.resolution().command().brakeD());
        rig.request(rig.displayA, RELEASE_BRAKE, List.of(), 0);
        rig.cycle(80 / 3.6);
        assertFalse(
                rig.results.getLast().accepted(),
                "last tick's lit button cannot override a fresh violation");
        var other = rig.circuit.registerMonitor(rig.location, UUID.randomUUID(), "other");
        other.drive(new TrainCircuitSystem.MonitorOutput(false, .4, false));
        rig.request(rig.displayA, RELEASE_BRAKE, List.of(), 0);
        rig.cycle(75 / 3.6);
        assertTrue(rig.results.getLast().accepted());
        assertEquals(LkjBrakeLights.OFF, views.getLast().brakes());
        assertEquals(.4, rig.circuit.resolution().command().brakeD());
    }

    @Test
    void ordinaryAndSpecialMarginsAndEmergencyOnlyWhenMoving() {
        var brake = new LkjBrakeControl();
        var ordinary = LkjBrakeControl.Limits.fixed(80, 3);
        brake.update(82, ordinary, false);
        assertEquals(SERVICE, brake.stage());
        brake.update(83, ordinary, false);
        assertEquals(EMERGENCY, brake.stage());
        brake.update(1, ordinary, false);
        assertFalse(brake.release());
        assertEquals(EMERGENCY, brake.stage());
        brake.update(0, ordinary, false);
        assertEquals(CLEAR, brake.stage());
        brake.update(82, LkjBrakeControl.Limits.fixed(80, 2), false);
        assertEquals(EMERGENCY, brake.stage());
        var stop = LkjBrakeControl.Limits.fixed(0, 3);
        brake.update(0, stop, true);
        brake.update(0, stop, true);
        assertEquals(CLEAR, brake.stage());
        brake.update(.1, stop, true);
        assertEquals(EMERGENCY, brake.stage());
    }

    @Test
    void distinctVehicleBrakeModelsAndStopTargetSurviveSignalUpgrade() {
        var curve = new LkjCurveState();
        var route = LkjCurveTest.route(List.of(new LkjCurve.Target("stop", 100, 0, true)));
        var vehicle = LkjCurveTest.vehicle(1);
        curve.configure(
                vehicle,
                route,
                new LkjRouteGrades(List.of(new LkjRouteGrades.Segment(0, 120, 0))),
                TrainGradeModel.create());
        var head = curve.pointZero(true);
        assertNotNull(head);
        var limits = LkjBrakeControl.Limits.curve(curve, head, false);
        // Synthetic level track, no response time. v² = 2*a*100 m at 1 and 2 m/s².
        // The LKJ selects the greatest feasible whole km/h. 50 fits, 51 requires 100.35 m.
        assertEquals(50, limits.service());
        assertEquals(49, limits.unload());
        assertEquals(72, limits.emergency(), .01);
        var emergency =
                new LkjCurve.Route(
                        0,
                        120,
                        route.targets(),
                        LkjVehicleData.BrakeMode.EMERGENCY,
                        route.context());
        assertEquals(LkjCurve.at(vehicle, emergency, 0).allowedSpeedKph(), limits.emergency());
        assertTrue(limits.emergency() > limits.service() + 3);
        var brake = new LkjBrakeControl();
        brake.update(limits.service(), limits, false);
        assertEquals(SERVICE, brake.stage());
        var open = LkjBrakeControl.Limits.fixed(120, 3);
        brake.update(10, open, false);
        assertFalse(brake.release());
        brake.update(0, open, false);
        assertEquals(SERVICE, brake.stage());
        assertTrue(brake.release());
        assertEquals(CLEAR, brake.stage());
    }

    @Test
    void serviceMemorySurvivesReloadButPermissionMustBeReevaluated() throws Exception {
        var rig = LkjTrackCodeTest.station(80, 0);
        rig.cycle(-80 / 3.6);
        rig.cycle(-70 / 3.6);
        assertTrue(rig.host.memory().brakes.releaseAllowed());
        var restored = new LkjMonitorHost(rig.host.id(), rig.host.save());
        rig.host.detach();
        var brake = restored.memory().brakes;
        assertEquals(SERVICE, brake.stage());
        assertEquals(75, brake.releaseSpeed());
        assertFalse(brake.releaseAllowed());
        restored.connect(new TrainCircuitSystem(null), rig.security, rig.location);
        long tick = rig.tick + 1; // World paused with the train.
        rig.provider.emit(
                TrainInputEvents.SPEED,
                new TrainInputEvents.Speed(76 / 3.6, rig.frame, rig.reference, Map.of()),
                tick);
        rig.security.sample(tick);
        restored.tick(tick);
        assertEquals(new TrainCircuitSystem.MonitorOutput(true, 1, false), restored.output());
        assertFalse(brake.releaseAllowed());
    }

    @Test
    void stoppingDoesNotResetAFaultAfterLossOfSpeed() throws Exception {
        var rig = LkjTrackCodeTest.station(80, 0);
        rig.cycle(83 / 3.6);
        assertTrue(rig.host.output().releaseAtStop());
        rig.security.sample(++rig.tick);
        rig.host.tick(rig.tick);
        rig.circuit.resolve();
        assertEquals(LkjMonitorHost.FAULT, rig.host.output());
        rig.cycle(0);
        assertTrue(rig.circuit.resolution().emergency());
    }
}
