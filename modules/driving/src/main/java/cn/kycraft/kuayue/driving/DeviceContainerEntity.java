package cn.kycraft.kuayue.driving;

/** Host persistence. Scanner does not need concrete block entity classes. */
public interface DeviceContainerEntity
        extends cn.kycraft.lattice.content.equipment.DeviceContainer.Host {
    DeviceInventory devices();

    default java.util.UUID controlIdentity() {
        return null;
    }

    default void controlIdentity(java.util.UUID id) {}

    default net.minecraft.nbt.CompoundTag controlData() {
        return new net.minecraft.nbt.CompoundTag();
    }

    default void controlData(net.minecraft.nbt.CompoundTag data) {}

    void devicesChanged();
}
