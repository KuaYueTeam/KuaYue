package cn.kycraft.kuayue.interlocking.signal.circuit;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.content.train.event.PhysicalRailContactsEvent;
import cn.kycraft.lattice.create.content.train.signal.CustomSegmentUtil;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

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

    public static void publishChanges(ServerTickEvent.Post event) {
        var data = Lattice.getBean(RailwayManager.class).getData();
        if (data == null) return;
        for (var segment : data.getSegments(SignalModule.INSULATOR_SEGMENT_ID)) {
            if (segment instanceof TrackCircuitSegment circuit) circuit.publishChange(event.getServer());
        }
    }

    public static Set<UUID> collectOccupiedSegments(Train train) {
        if (train == null || train.graph == null || train.derailed
                || PhysicalRailContactsEvent.providesContactsFor(train)) return Set.of();

        var lookup = Lattice.getBean(CustomSegmentUtil.class);
        var occupied = new HashSet<UUID>();
        for (var car : TrainDeviceManager.getManager(train).carriages())
            CarriageTrackContacts.TYPE.get(car).collect(lookup, occupied);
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
