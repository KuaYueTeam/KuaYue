package cn.kycraft.kuayue.driving;

/** Implemented by carrier-independent host blocks. Moving blocks use the same slot layout. */
public interface DeviceContainer {
    int deviceSlots();

    DeviceType.Role deviceRole();

    default DeviceInventory inventory() {
        return new DeviceInventory(deviceSlots(), deviceRole());
    }

    default boolean controls() {
        return false;
    }
}
