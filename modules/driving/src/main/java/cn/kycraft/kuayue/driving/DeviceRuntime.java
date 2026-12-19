package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.nbt.CompoundTag;

/** A physical item's runtime. TDS calls it even with no player or menu present. */
public interface DeviceRuntime extends AutoCloseable {
    record Context(TrainDeviceManager manager, TrainDeviceLocation location) {}

    enum Lamp {
        OFF,
        READY,
        ACTIVE,
        FAULT
    }

    record Status(Lamp lamp, String message, long activityTick) {
        public static Status offline() {
            return new Status(Lamp.OFF, "离线", Long.MIN_VALUE);
        }
    }

    default void connect(Context context) {}

    default void updateInputs(long tick) {}

    default void updateMonitors(long tick) {}

    default CompoundTag save() {
        return new CompoundTag();
    }

    /** Return true when durable item state needs writing. */
    default boolean consumePersistenceDirty() {
        return false;
    }

    default Status status() {
        return Status.offline();
    }

    /** Called when the physical item is removed, including device-specific binding cleanup. */
    default void removed() {
        close();
    }

    default void detach() {
        close();
    }

    @Override
    default void close() {}
}
