package cn.kycraft.kuayue.driving;

/** Only the driving console carries cab state in addition to its instruments. */
public interface DeviceContainer extends cn.kycraft.lattice.content.equipment.DeviceContainer {
    @Override
    default DeviceInventory inventory() {
        return new DeviceInventory(deviceLayout());
    }

    default boolean controls() {
        return false;
    }
}
