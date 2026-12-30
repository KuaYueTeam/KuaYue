package cn.kycraft.kuayue.interlocking.signal.circuit;

import cn.kycraft.lattice.create.content.train.event.RailContactOwner;
import cn.kycraft.lattice.create.content.train.signal.CustomTrackSegment;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.NeoForge;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 轮轴分路和异常输入逐刻重新采集。异常使轨道继电器落下，但不产生虚构的列车。 */
public class TrackCircuitSegment extends CustomTrackSegment {

    private final Set<RailContactOwner> owners = new LinkedHashSet<>();
    private final Set<RailContactOwner> pendingSweeps = new LinkedHashSet<>();
    private Set<RailContactOwner> lastPublished = Set.of();

    private boolean abnormal;
    private boolean removed;
    private Map<String, String> codes = Map.of();

    /** 返回本区段当前可接收的轨道码。 */
    public Map<String, String> codes() { return codes; }

    /** 异常期间禁止发码，恢复后须由联锁重新输出。 */
    public void codes(Map<String, String> values) {
        codes = isAbnormal() ? Map.of() : Map.copyOf(values);
    }

    @Override
    public void onRemoved() {
        if (removed) return;
        removed = true;
        TrackInsulator.retired();
        codes = Map.of();
        NeoForge.EVENT_BUS.post(new TrackCircuitRemovedEvent(segmentId));
    }

    // 物理引擎的已提交位移可早于全局清零。只在本次联锁采样前合并一次。
    void recordSweep(RailContactOwner owner) {
        pendingSweeps.add(owner);
    }

    void publishChange(MinecraftServer server) {
        if (!pendingSweeps.isEmpty()) {
            owners.addAll(pendingSweeps);
            pendingSweeps.clear();
        }
        if (isAbnormal() || lastPublished.equals(owners)) return;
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
        abnormal = false;
    }

    /** 本刻有异常输入。多个来源只要有一个异常，本刻就不能证明空闲。 */
    public void markAbnormal() {
        abnormal = true;
        codes = Map.of();
    }

    /** 供联锁区分真实分路与异常落下，避免用故障证明列车通过。 */
    public boolean isAbnormal() {
        return removed || abnormal;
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

    /** 轨道继电器落下条件为异常或有轮轴分路。 */
    public boolean hasOccupied() {
        return isAbnormal() || !owners.isEmpty();
    }

    public Set<RailContactOwner> getOwners() {
        return Set.copyOf(owners);
    }
}
