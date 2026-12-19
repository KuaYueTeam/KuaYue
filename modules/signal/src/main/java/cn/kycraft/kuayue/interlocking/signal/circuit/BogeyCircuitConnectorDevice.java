package cn.kycraft.kuayue.interlocking.signal.circuit;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.trains.entity.Train;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import cn.kycraft.lattice.create.content.train.event.PhysicalRailContactsEvent;
import cn.kycraft.lattice.create.content.train.graph.RailwayData;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;
import cn.kycraft.lattice.create.content.train.signal.CustomTrackSegment;
import cn.kycraft.lattice.utils.ValueInspectionUtils;

import net.minecraft.world.level.Level;

import org.slf4j.Logger;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** 按本次采样的轮轨接触点（含同一 tick 扫过的短区段）在列车位移后发布轨道电路占用。 */
public class BogeyCircuitConnectorDevice extends TrainDeviceSystem {

    private static final Logger LOGGER = LogUtils.getLogger();
    private final CircuitOccupancy occupancy = new CircuitOccupancy();
    private final Set<UUID> sweptThisTick = new LinkedHashSet<>();

    public BogeyCircuitConnectorDevice(TrainDeviceManager manager) {
        super(manager);
    }

    public void recordSweptSegment(UUID segmentId) {
        if (segmentId == null || !shouldCollect()) return;
        sweptThisTick.add(segmentId);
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
        refreshAndApply();
        if (LOGGER.isDebugEnabled()) {
            Train train = this.manager == null ? null : this.manager.getTrain();
            String key =
                    getClass().getName()
                            + "::"
                            + (train == null ? "none" : train.id)
                            + "::occupiedSegments";
            ValueInspectionUtils.INSTANCE.print(
                    key,
                    occupancy.segments(),
                    () -> LOGGER.debug("OccupiedSegments changed for {}: {}", key, occupancy.segments()));
        }
    }

    public void refreshAndApply() {
        if (!shouldCollect()) {
            sweptThisTick.clear();
            occupancy.reseed(Set.of());
        } else {
            Set<UUID> collected = new LinkedHashSet<>(collectSegments());
            if (!sweptThisTick.isEmpty()) {
                collected.addAll(sweptThisTick);
                sweptThisTick.clear();
            }
            occupancy.reseed(collected);
        }

        occupancy.apply(this::resolveSegment, this::applyToCircuit);
    }

    protected boolean shouldCollect() {
        Train train = this.manager == null ? null : this.manager.getTrain();
        return train != null
                && !train.derailed
                && !PhysicalRailContactsEvent.providesContactsFor(train);
    }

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
