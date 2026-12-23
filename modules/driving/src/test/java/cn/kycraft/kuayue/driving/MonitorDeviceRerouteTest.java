package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents;
import cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem;

import net.minecraft.core.BlockPos;

import org.junit.jupiter.api.Test;

import java.util.*;

class MonitorDeviceRerouteTest {
    @Test
    void carriageReindexRelocatesHostWithoutDetachingState() {
        var circuit = new TrainCircuitSystem(null);
        var security = new TrainSecuritySystem(null);
        UUID trainId = UUID.randomUUID();
        UUID carriageId = UUID.randomUUID();
        UUID hostId = UUID.randomUUID();
        BlockPos pos = new BlockPos(1, 2, 3);
        var initialLoc = new TrainDeviceLocation(trainId, 0, carriageId, pos);

        var host = new LkjMonitorHost(hostId);
        host.connect(circuit, security, initialLoc);

        UUID probeId = UUID.randomUUID();
        var providerLoc = new TrainDeviceLocation(trainId, 0, carriageId, BlockPos.ZERO);
        var emitter =
                security.register(
                        providerLoc,
                        probeId,
                        new TrainSecuritySystem.Capability(
                                "sensor",
                                cn.kycraft.lattice.create.content.train.security.TrainSignalProvider
                                                .Input
                                        ::unavailable));
        security.selectProvider(providerLoc, probeId);
        emitter.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(20.0), 1);
        security.sample(1);
        host.tick(1);
        assertEquals(LkjMonitorHost.Status.CURVE_UNAVAILABLE, host.status());

        // Deliver tick-2 speed before reindexing; if connect() called detach(), sourceValid and
        // speedTick would be wiped and tick(2) would drop to INPUT_UNAVAILABLE.
        emitter.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(20.0), 2);
        security.sample(2);
        var reindexedLoc = new TrainDeviceLocation(trainId, 1, carriageId, pos);
        host.connect(circuit, security, reindexedLoc);
        host.tick(2);

        assertEquals(
                LkjMonitorHost.Status.CURVE_UNAVAILABLE,
                host.status(),
                "pure carriage reindex must relocate host without calling detach()");
    }
}
