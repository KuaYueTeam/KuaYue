package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.registration.train.TrainDeviceReg;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceReg;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;
import java.util.function.BiFunction;

/** Vehicle devices opt into CDS; an arbitrary ground module in the same rack does not. */
public final class DeviceType extends DeviceReg<DeviceRuntime> {
    private final TrainDeviceReg<DeviceRuntime> train =
            TrainDeviceReg.bind(this)
                    .connect(
                            (mount, runtime) -> {
                                try {
                                    runtime.connect(new DeviceRuntime.Context(mount.carriage(), mount.location()));
                                    return runtime::detach;
                                } catch (RuntimeException failure) {
                                    try {
                                        runtime.detach();
                                    } catch (RuntimeException cleanup) {
                                        failure.addSuppressed(cleanup);
                                    }
                                    throw failure;
                                }
                            })
                    .refresh(
                            (mount, runtime) ->
                                    runtime.refresh(
                                            new DeviceRuntime.Context(
                                                    mount.carriage(), mount.location())))
                    .inputs(DeviceRuntime::updateInputs)
                    .monitors(DeviceRuntime::updateMonitors)
                    .register();

    public DeviceType(
            ResourceLocation id,
            String title,
            Role role,
            BiFunction<UUID, CompoundTag, DeviceRuntime> factory) {
        this(id, title, role, 1, factory);
    }

    public DeviceType(
            ResourceLocation id,
            String title,
            Role role,
            int units,
            BiFunction<UUID, CompoundTag, DeviceRuntime> factory) {
        this(id, title, role, units, factory, false);
    }

    DeviceType(ResourceLocation id, String title, Role role, int units,
               BiFunction<UUID, CompoundTag, DeviceRuntime> factory, boolean worldTick) {
        super(id, title, role, units, factory, worldTick);
    }

    private java.util.function.UnaryOperator<CompoundTag> disconnected = java.util.function.UnaryOperator.identity();

    DeviceType onPowerLoss(java.util.function.UnaryOperator<CompoundTag> filter) {
        disconnected = filter;
        return this;
    }

    CompoundTag itemState(CompoundTag installed) {
        return disconnected.apply(installed);
    }

    public TrainDeviceReg<DeviceRuntime> train() {
        return train;
    }
}
