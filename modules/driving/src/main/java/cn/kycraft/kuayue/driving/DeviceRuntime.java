package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.device.*;

/** A physical item's runtime. CDS calls it even with no player or menu present. */
public interface DeviceRuntime extends cn.kycraft.lattice.content.equipment.InstalledDevice {
    record Context(CarriageDeviceManager manager, TrainDeviceLocation location) {}

    default void connect(Context context) {}

    default void refresh(Context context) {}

    default void updateInputs(long tick) {}

    /** Server-level services for mounted instruments, including when the cab menu is closed. */
    default void carrierTick(net.minecraft.server.level.ServerLevel level) {}

    default void updateMonitors(long tick) {}

    default void detach() {
        close();
    }
}
