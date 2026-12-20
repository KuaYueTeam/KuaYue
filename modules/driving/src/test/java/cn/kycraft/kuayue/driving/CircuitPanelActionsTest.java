package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;
import cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem;
import cn.kycraft.lattice.create.content.train.security.TrainSignalProvider;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class CircuitPanelActionsTest {
    private static cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation location() {
        return new cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation(
                UUID.randomUUID(), 0, UUID.randomUUID(), net.minecraft.core.BlockPos.ZERO);
    }

    @Test
    void nativeModeKeepsProtectionAndBypassOnlyTouchesItsTarget() {
        var circuit = new TrainCircuitSystem(null);
        var security = new TrainSecuritySystem(null);
        var location = location();
        UUID cab = UUID.randomUUID(), a = UUID.randomUUID(), b = UUID.randomUUID();
        circuit.registerCab(location, cab, "cab")
                .submit(
                        new TrainCircuitSystem.CabInput(
                                CabCommand.Reverser.FORWARD, 1, 0, 0, false));
        circuit.registerMonitor(location, a, "a")
                .drive(new TrainCircuitSystem.MonitorOutput(true, .5, false));
        circuit.registerMonitor(location, b, "b")
                .drive(new TrainCircuitSystem.MonitorOutput(true, .8, false));
        CircuitPanelActions.apply(circuit, security, location, cab, "tcs_master", 1);
        CircuitPanelActions.apply(circuit, security, location, cab, "tcs_mode", 0);
        CircuitPanelActions.apply(circuit, security, location, cab, "tcs_bypass:" + a, 1);
        var result = circuit.resolve();
        assertEquals(TrainCircuitSystem.TractionMode.NATIVE, result.mode());
        assertTrue(result.tractionBlocked());
        assertEquals(.8, result.command().brakeD());
        assertFalse(result.activeMonitors().contains(a));
        assertTrue(result.activeMonitors().contains(b));
    }

    @Test
    void nonMasterCannotReleaseOtherCabAndEditingHandlesDoesNotSelectIt() {
        var circuit = new TrainCircuitSystem(null);
        var security = new TrainSecuritySystem(null);
        var location = location();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        circuit.registerCab(location, a, "a");
        var other = circuit.registerCab(location, b, "b");
        CircuitPanelActions.apply(circuit, security, location, a, "tcs_master", 1);
        other.submit(new TrainCircuitSystem.CabInput(CabCommand.Reverser.REVERSE, 1, 0, 0, false));
        CircuitPanelActions.apply(circuit, security, location, b, "tcs_master", 0);
        assertTrue(
                circuit.devices(location).stream().anyMatch(d -> d.id().equals(a) && d.selected()));
        assertFalse(
                circuit.devices(location).stream().anyMatch(d -> d.id().equals(b) && d.selected()));
    }

    @Test
    void collectorSelectionAndBypassAreExplicitAndIndependentOfTraction() {
        var circuit = new TrainCircuitSystem(null);
        var security = new TrainSecuritySystem(null);
        var location = location();
        UUID source = UUID.randomUUID();
        security.register(
                location,
                source,
                new TrainSecuritySystem.Capability(
                        "source", TrainSignalProvider.Input::unavailable));
        CircuitPanelActions.apply(circuit, security, location, null, "tcs_source:" + source, 1);
        CircuitPanelActions.apply(circuit, security, location, null, "tcs_bypass:" + source, 1);
        assertTrue(security.providers(location).getFirst().selected());
        assertTrue(security.providers(location).getFirst().bypassed());
        CircuitPanelActions.apply(circuit, security, location, null, "tcs_bypass:not-an-id", 0);
        CircuitPanelActions.apply(circuit, security, location, null, "tcs_mode", 8);
        assertTrue(security.providers(location).getFirst().bypassed());
        assertEquals(TrainCircuitSystem.TractionMode.LATTICE, circuit.tractionMode(location));
    }
}
