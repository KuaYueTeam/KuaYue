package cn.kycraft.kuayue.interlocking.signal.circuit;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import com.mojang.logging.LogUtils;
import com.simibubi.create.content.trains.entity.Train;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import cn.kycraft.lattice.create.content.train.graph.RailwayData;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;
import cn.kycraft.lattice.utils.ValueInspectionUtils;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

/** 按本次采样的轮轨接触点发布 Create 列车的轨道电路占用。 */
public class BogeyCircuitConnectorDevice extends TrainDeviceSystem {

    private static final Logger LOGGER = LogUtils.getLogger();
    private final CircuitOccupancy occupancy = new CircuitOccupancy();

    public BogeyCircuitConnectorDevice(TrainDeviceManager manager) {
        super(manager);
    }

    @Override
    public void notifySignalCollection() {
        // Create 侧重算占用的时机（落地/编组变化），这里也同步刷新一次
        refresh();
    }

    @Override
    public void earlyTick(Level level) {
        refresh();

        RailwayData data = Lattice.getBean(RailwayManager.class).getData();
        Train train = this.manager.getTrain();
        occupancy.apply(
                segmentId -> data.getSegment(SignalModule.INSULATOR_SEGMENT_ID, segmentId),
                circuit -> circuit.occupy(train)
        );
    }

    @Override
    public void tick(Level level) {
        super.tick(level);
        if (LOGGER.isDebugEnabled()) {
            ValueInspectionUtils.INSTANCE.print(getClass().getName() + "::occupiedSegments", occupancy.segments(),
                    () -> LOGGER.debug("OccupiedSegments changed: {}", occupancy.segments()));
        }
    }

    private void refresh() {
        occupancy.reseed(TrainSignalCollector.collectOccupiedSegments(this.manager.getTrain()));
    }
}
