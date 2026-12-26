package cn.kycraft.kuayue.interlocking.signal.circuit;

import cn.kycraft.lattice.create.content.train.signal.CustomSegmentUtil;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;

import java.util.Set;
import java.util.UUID;

/** 轮轴的物理位置不依赖车厢设备地址。单转向架车允许第二个转向架为空。 */
final class CarriageTrackContacts {
    private CarriageTrackContacts() {}

    static boolean collect(Carriage car, TrackGraph graph, CustomSegmentUtil lookup, Set<UUID> occupied) {
        boolean found = false;
        for (var bogey : car.bogeys) {
            if (bogey == null) continue;
            found = true;
            if (!add(lookup, graph, bogey.leading(), occupied)
                    || !add(lookup, graph, bogey.trailing(), occupied)) return false;
        }
        return found;
    }

    private static boolean add(CustomSegmentUtil lookup, TrackGraph graph, TravellingPoint point,
                               Set<UUID> occupied) {
        if (point == null || point.edge == null) return false;
        var circuit = TrainSignalCollector.at(lookup, graph, point);
        // 轮位有效但位于未装轨道电路的轨道，同样是一次完整采样。
        if (circuit != null) occupied.add(circuit.id());
        return true;
    }
}
