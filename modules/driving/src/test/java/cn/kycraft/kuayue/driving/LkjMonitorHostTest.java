package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.drive.TrainGradeModel;
import cn.kycraft.lattice.create.content.train.security.TrainSignalProvider;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.UUID;

/** Synthetic game fixtures; no equipment thresholds or hardware protocol is claimed. */
class LkjMonitorHostTest {
    private static TrainSignalProvider.Input speed(double value) {
        return new TrainSignalProvider.Input(
                OptionalDouble.of(value),
                OptionalDouble.empty(),
                Optional.empty(),
                OptionalInt.empty(),
                Optional.empty());
    }

    private static LkjMonitorHost configured(TrainCircuitSystem circuit, double limit) {
        var host = new LkjMonitorHost(UUID.randomUUID());
        host.state()
                .lkjCurve
                .configure(
                        LkjCurveTest.vehicle(1),
                        new LkjCurve.Route(
                                0,
                                limit,
                                List.of(),
                                LkjVehicleData.BrakeMode.SERVICE,
                                LkjCurveTest.CONTEXT),
                        null,
                        TrainGradeModel.create());
        host.connect(circuit);
        return host;
    }

    @Test
    void unloadsWithoutAMenuAndWithdrawsOnlyItsOwnRequestAfterHysteresis() {
        var circuit = new TrainCircuitSystem(null);
        var host = configured(circuit, 40);
        for (int tick = 0; tick < 20; tick++) host.accept(speed(38));
        assertEquals(20, host.cycles());
        assertEquals(LkjMonitorHost.Status.MONITORING, host.status());
        assertTrue(circuit.resolve().tractionBlocked());
        assertEquals(0, circuit.resolve().command().brakeD());
        assertFalse(circuit.resolve().emergency());
        var other = circuit.registerMonitor(UUID.randomUUID(), "independent request");
        other.drive(new TrainCircuitSystem.MonitorOutput(false, .4, false));
        host.accept(speed(37));
        assertEquals(LkjMonitorHost.Status.MONITORING, host.status());
        assertEquals(LkjMonitorHost.CLEAR, host.output());
        assertEquals(.4, circuit.resolve().command().brakeD());
    }

    @Test
    void missingSpeedOrConfigurationIsNotAdvertisedAsProtection() {
        var circuit = new TrainCircuitSystem(null);
        var host = configured(circuit, 40);
        host.accept(TrainSignalProvider.Input.unavailable());
        assertEquals(LkjMonitorHost.Status.INPUT_UNAVAILABLE, host.status());
        assertFalse(circuit.resolve().controlled());
        host.state().lkjCurve.vehicleData = null;
        host.accept(speed(80));
        assertEquals(LkjMonitorHost.Status.CURVE_UNAVAILABLE, host.status());
        assertEquals(LkjMonitorHost.CLEAR, host.output());
    }

    @Test
    void bypassAndUnloadingAreIndependentForEachPhysicalHost() {
        var circuit = new TrainCircuitSystem(null);
        var first = configured(circuit, 30);
        var second = configured(circuit, 40);
        first.accept(speed(31));
        second.accept(speed(38));
        circuit.setBypassed(first.id(), true);
        assertEquals(List.of(second.id()), circuit.resolve().activeMonitors());
        second.accept(speed(37));
        circuit.setBypassed(second.id(), true);
        second.close();
        assertTrue(circuit.resolve().activeMonitors().isEmpty());
        assertFalse(circuit.resolve().emergency());
        assertEquals(0, circuit.resolve().command().brakeD());
        assertEquals(LkjMonitorHost.Status.OFFLINE, second.status());
        assertEquals(LkjCurve.Status.DISCONNECTED, second.curveInput().status());
        circuit.setBypassed(first.id(), false);
        assertTrue(circuit.resolve().controlled());
        second.connect(circuit);
        second.accept(speed(37));
        assertEquals(LkjMonitorHost.Status.MONITORING, second.status());
    }

    @Test
    void hostOwnsSettingsAndReloadRequiresExplicitCurveInitialization() {
        var circuit = new TrainCircuitSystem(null);
        var first = configured(circuit, 40);
        first.state().settings.set(LkjSettings.Field.DRIVER, "123");
        var restored = new LkjMonitorHost(first.id(), first.save());
        assertEquals("123", restored.state().settings.get(LkjSettings.Field.DRIVER));
        assertNotSame(first.state(), restored.state());
        restored.connect(new TrainCircuitSystem(null));
        restored.accept(speed(70));
        assertEquals(LkjMonitorHost.Status.CURVE_UNAVAILABLE, restored.status());
    }

    @Test
    void badSpeedAfterArmingRequestsAFaultEmergencyInsteadOfRemovingProtection() {
        var circuit = new TrainCircuitSystem(null);
        var host = configured(circuit, 40);
        host.accept(speed(60));
        for (double invalid : new double[] {Double.NaN, Double.POSITIVE_INFINITY, -1}) {
            host.accept(speed(invalid));
            assertEquals(LkjMonitorHost.Status.FAULT, host.status());
            assertTrue(circuit.resolve().emergency());
            assertEquals(LkjMonitorHost.FAULT, host.output());
        }
    }

    @Test
    void losingACurveAfterSuccessfulMonitoringAlsoRequestsAFaultEmergency() {
        var circuit = new TrainCircuitSystem(null);
        var host = configured(circuit, 40);
        host.accept(speed(20));
        host.state().lkjCurve.vehicleData = null;
        host.accept(speed(20));
        assertEquals(LkjMonitorHost.Status.FAULT, host.status());
        assertTrue(circuit.resolve().emergency());
    }

    @Test
    void physicalMemoryFollowsAHostToAnotherTrainWithoutSharingControlConnections() {
        var originalCircuit = new TrainCircuitSystem(null);
        var first = configured(originalCircuit, 40);
        first.accept(speed(20));
        var nextCircuit = new TrainCircuitSystem(null);
        var moved = new LkjMonitorHost(first.id(), first.memory());
        moved.connect(nextCircuit);
        assertSame(first.state(), moved.state());
        first.close();
        moved.accept(speed(50));
        assertEquals(LkjMonitorHost.Status.BRAKING, moved.status());
        assertEquals(1, nextCircuit.resolve().command().brakeD());
        moved.accept(TrainSignalProvider.Input.unavailable());
        assertTrue(nextCircuit.resolve().emergency());
    }

    @Test
    void invalidDutySwitchTagFallsBackSafelyToMain() {
        var tag = new net.minecraft.nbt.CompoundTag();
        tag.putString("DutySwitch", "CORRUPTED_VALUE");
        var host = new LkjMonitorHost(UUID.randomUUID(), tag);
        assertEquals(LkjMonitorHost.DutyPosition.MAIN, host.dutyPosition());

        var intTag = new net.minecraft.nbt.CompoundTag();
        intTag.putInt("DutySwitch", 99);
        assertEquals(
                LkjMonitorHost.DutyPosition.MAIN, LkjMonitorHost.parseDutyPosition(intTag));

        var validTag = new net.minecraft.nbt.CompoundTag();
        validTag.putString("DutySwitch", "ISOLATED");
        assertEquals(
                LkjMonitorHost.DutyPosition.ISOLATED, LkjMonitorHost.parseDutyPosition(validTag));
    }
}
