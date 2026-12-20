package cn.kycraft.kuayue.interlocking.signal.circuit;

import cn.kycraft.lattice.create.content.train.device.AxleReference;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import net.neoforged.bus.api.Event;
import java.util.UUID;

/** One physical axle passage, consumed by installed onboard systems. */
public final class InsulatorPassageEvent extends Event {
    private final TrainDeviceManager train;
    private final AxleReference axle;
    private final UUID joint;

    public InsulatorPassageEvent(TrainDeviceManager train, AxleReference axle, UUID joint) {
        this.train = train;
        this.axle = axle;
        this.joint = joint;
    }

    public TrainDeviceManager train() { return train; }
    public AxleReference axle() { return axle; }
    public UUID joint() { return joint; }
}
