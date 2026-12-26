package cn.kycraft.kuayue.interlocking.signal.circuit;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.event.PhysicalRailContactsEvent;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;
import cn.kycraft.lattice.create.content.train.signal.CustomSegmentUtil;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class TrainSignalCollector {
    private TrainSignalCollector() {}

    public static void collectPhysicalContacts(PhysicalRailContactsEvent event) {
        var lookup = Lattice.getBean(CustomSegmentUtil.class);
        event.forEachContact((body, graph, point) -> {
            var circuit = at(lookup, graph, point);
            if (circuit != null) circuit.occupy(body);
        });
    }

    /** 在联锁读取前汇总本刻分路。仅检查仍在运行的列车，解编后自然出清。 */
    public static void publishChanges(ServerTickEvent.Post event) {
        var data = Lattice.getBean(RailwayManager.class).getData();
        if (data == null) return;
        int tick = event.getServer().getTickCount();
        for (var train : Create.RAILWAYS.trains.values()) {
            var manager = TrainDeviceManager.getManager(train);
            if (manager == null) continue;
            var connector = manager.getSystem(SignalModule.BOGEY_CIRCUIT_CONNECTOR);
            if (connector != null) connector.checkSample(tick);
        }
        for (var segment : data.getSegments(SignalModule.INSULATOR_SEGMENT_ID)) {
            if (segment instanceof TrackCircuitSegment circuit) circuit.publishChange(event.getServer());
        }
    }

    /** 返回轮轴实际占用的区段。空集合表示已出清，缺图或轮位不完整时返回 null。 */
    @Nullable
    public static Set<UUID> collectOccupiedSegments(Train train) {
        if (train == null || train.derailed || PhysicalRailContactsEvent.providesContactsFor(train))
            return Set.of();
        if (train.graph == null || train.carriages.isEmpty()) return null;

        var lookup = Lattice.getBean(CustomSegmentUtil.class);
        var occupied = new HashSet<UUID>();
        for (var car : train.carriages)
            if (!CarriageTrackContacts.collect(car, train.graph, lookup, occupied)) return null;
        return occupied;
    }

    /** Sample the current transmitter even at rest. Occupancy alone cannot identify a code. */
    public static Map<String, String> codesAt(TrackGraph graph, TravellingPoint point) {
        if (graph == null || point == null || point.edge == null) return Map.of();
        var circuit = at(Lattice.getBean(CustomSegmentUtil.class), graph, point);
        return circuit == null ? Map.of() : circuit.codes();
    }

    static TrackCircuitSegment at(CustomSegmentUtil lookup, TrackGraph graph, TravellingPoint point) {
        if (point == null || point.edge == null) return null;
        var segment = lookup.getSegment(graph, point.edge, SignalModule.INSULATOR.getEdgePoint().getEntry(),
                point.position);
        return segment instanceof TrackCircuitSegment circuit ? circuit : null;
    }
}
