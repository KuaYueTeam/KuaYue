package cn.kycraft.kuayue.interlocking.signal.circuit;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.trains.entity.Train;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import cn.kycraft.lattice.create.content.train.event.PhysicalRailContactsEvent;
import cn.kycraft.lattice.create.content.train.event.RailContactOwner;
import cn.kycraft.lattice.create.content.train.graph.RailwayData;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;
import cn.kycraft.lattice.create.content.train.signal.CustomTrackSegment;

import net.minecraft.world.level.Level;

import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** 按本次采样的轮轨接触点（含同一 tick 扫过的短区段）在列车位移后发布轨道电路占用。 */
public class BogeyCircuitConnectorDevice extends TrainDeviceSystem {

    private static final Logger LOGGER = LogUtils.getLogger();
    private final CircuitOccupancy occupancy = new CircuitOccupancy();
    private final Set<UUID> sweptThisTick = new LinkedHashSet<>();
    private Set<UUID> lastLogged;
    private int lastSampleTick = Integer.MIN_VALUE;

    public BogeyCircuitConnectorDevice(TrainDeviceManager manager) {
        super(manager);
    }

    /** 仅由已提交的过轴回调调用。物理车沿用轮轨接触的归属，跳过影子车轮位扫描。 */
    public void recordSweptSegment(UUID segmentId) {
        if (segmentId == null) return;
        var physical = physicalOwner();
        if (physical != null) {
            if (resolveSegment(segmentId) instanceof TrackCircuitSegment circuit)
                circuit.recordSweep(physical);
        } else if (shouldCollect()) {
            sweptThisTick.add(segmentId);
        }
    }

    @Nullable
    protected RailContactOwner physicalOwner() {
        Train train = manager == null ? null : manager.getTrain();
        return train != null && !train.derailed && PhysicalRailContactsEvent.providesContactsFor(train)
                ? RailContactOwner.create(train.id) : null;
    }

    public CircuitOccupancy occupancy() {
        return occupancy;
    }

    @Override
    public void notifySignalCollection() {
        refreshAndApply();
    }

    @Override
    public void earlyTick(Level level) {
        // 清空上一 tick 遗留的子 tick 扫掠记录；实际占用在列车位移后的 tick() 写入。
        sweptThisTick.clear();
    }

    @Override
    public void tick(Level level) {
        if (level != null) super.tick(level);
        if (level != null && level.isClientSide) return;
        if (sampleAndApply()) lastSampleTick = level == null ? 0 : level.getServer().getTickCount();
        if (changedForDebug(LOGGER.isDebugEnabled())) {
            Train train = manager == null ? null : manager.getTrain();
            LOGGER.debug("OccupiedSegments changed for {}: {}", train == null ? null : train.id, lastLogged);
        }
    }

    boolean changedForDebug(boolean enabled) {
        if (!enabled) {
            lastLogged = null;
            return false;
        }
        if (occupancy.segments().equals(lastLogged)) return false;
        lastLogged = Set.copyOf(occupancy.segments());
        return true;
    }

    // 缺图时 Create 可能跳过整个设备 tick。只给本车上次成功采到的区段输入异常。
    void checkSample(int tick) {
        if (lastSampleTick == tick || occupancy.isEmpty() || !shouldCollect()) return;
        occupancy.apply(this::resolveSegment, TrackCircuitSegment::markAbnormal);
    }

    /** 在列车初次收集信号时同步当前轮位。 */
    public void refreshAndApply() {
        sampleAndApply();
    }

    private boolean sampleAndApply() {
        if (!shouldCollect()) {
            sweptThisTick.clear();
            occupancy.reseed(Set.of());
            return false;
        }
        var sampled = collectSegments();
        if (sampled == null) return false;
        if (sweptThisTick.isEmpty()) {
            occupancy.reseed(sampled);
        } else {
            var combined = new LinkedHashSet<>(sampled);
            combined.addAll(sweptThisTick);
            occupancy.reseed(combined);
            sweptThisTick.clear();
        }
        occupancy.apply(this::resolveSegment, this::applyToCircuit);
        return true;
    }

    protected boolean shouldCollect() {
        Train train = this.manager == null ? null : this.manager.getTrain();
        return train != null
                && !train.derailed
                && !PhysicalRailContactsEvent.providesContactsFor(train);
    }

    @Nullable
    protected Set<UUID> collectSegments() {
        Train train = this.manager == null ? null : this.manager.getTrain();
        return train == null ? Set.of() : TrainSignalCollector.collectOccupiedSegments(train);
    }

    protected void applyToCircuit(TrackCircuitSegment circuit) {
        Train train = this.manager == null ? null : this.manager.getTrain();
        if (train != null) circuit.occupy(train);
    }

    protected CustomTrackSegment resolveSegment(UUID segmentId) {
        RailwayData data = railwayData();
        return data == null ? null : data.getSegment(SignalModule.INSULATOR_SEGMENT_ID, segmentId);
    }

    protected RailwayData railwayData() {
        if (!Lattice.getContext().isRunning()) return null;
        RailwayManager railwayManager = Lattice.getBean(RailwayManager.class);
        return railwayManager == null ? null : railwayManager.getData();
    }
}
