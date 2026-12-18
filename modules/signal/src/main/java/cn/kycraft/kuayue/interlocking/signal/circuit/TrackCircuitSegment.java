package cn.kycraft.kuayue.interlocking.signal.circuit;

import com.simibubi.create.content.trains.entity.Train;
import cn.kycraft.lattice.create.content.train.signal.CustomTrackSegment;
import cn.kycraft.lattice.create.content.train.event.RailContactOwner;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.NeoForge;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * 轨道电路区段：每 tick 由 {@code RailwayData.onEarlyGlobalTick} 清空，再由各列车的
 * {@link BogeyCircuitConnectorDevice} 按几何结果重新标回，所以占用是每 tick 重算的快照。
 *
 * <p>占用者保存带类型的 ID，每 tick 清空重采，不强引用列车或物理体。</p>
 */
public class TrackCircuitSegment extends CustomTrackSegment {

    private final Set<RailContactOwner> owners = new LinkedHashSet<>();

    private Set<RailContactOwner> lastPublished = Set.of();

    private boolean removed;
    private java.util.Map<String, String> codes = java.util.Map.of();

    public java.util.Map<String, String> codes() { return codes; }
    public void codes(java.util.Map<String, String> values) { codes = java.util.Map.copyOf(values); }


    @Override
    public void onRemoved() {
        removed = true;
        NeoForge.EVENT_BUS.post(new TrackCircuitRemovedEvent(segmentId));
    }

    void publishChange(MinecraftServer server) {
        if (removed || lastPublished.equals(owners)) return;
        var previous = lastPublished;
        lastPublished = Set.copyOf(owners);
        NeoForge.EVENT_BUS.post(new TrackCircuitOccupancyChangedEvent(server, segmentId, previous, lastPublished));
    }

    public TrackCircuitSegment(UUID segmentId) {
        super(segmentId);
    }

    public UUID id() {
        return segmentId;
    }

    @Override
    public void onEarlyGlobalTick() {
        owners.clear();
    }

    public void occupy(Train train) {
        if (train != null) {
            occupy(RailContactOwner.create(train.id));
        }
    }

    void occupy(RailContactOwner owner) {
        if (owner != null) {
            owners.add(owner);
        }
    }

    public boolean hasOccupied() {
        return !owners.isEmpty();
    }

    public Set<RailContactOwner> getOwners() {
        return Set.copyOf(owners);
    }
}
