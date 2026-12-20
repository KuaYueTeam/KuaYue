package cn.kycraft.kuayue.driving;

import net.minecraft.resources.ResourceLocation;

/** Each type contributes its own runtime. The carrier scanner has no type switches. */
public final class BuiltinDevices {
    private BuiltinDevices() {}

    public static final DeviceType LKJ_DISPLAY =
            type("lkj_display", "LKJ2000 显示器", DeviceType.Role.INSTRUMENT, LkjInstrument::new);
    public static final DeviceType CIR =
            type("cir_radio", "CIR", DeviceType.Role.INSTRUMENT, CirInstrument::new);
    public static final DeviceType HOST =
            type("lkj_host_board", "LKJ 主机板", DeviceType.Role.EQUIPMENT, HostDevice::new);
    public static final DeviceType CREATE =
            collector("create_collector_board", "Create 采集板", MonitorEquipmentBlock.Kind.CREATE);
    public static final DeviceType LATTICE =
            collector("lattice_collector_board", "Lattice 采集板", MonitorEquipmentBlock.Kind.LATTICE);
    public static final DeviceType LOCONAUTICS =
            collector(
                    "loconautics_collector_board",
                    "Loconautics 采集板",
                    MonitorEquipmentBlock.Kind.LOCONAUTICS);
    public static final DeviceType SIMURAIL =
            collector(
                    "simurail_collector_board",
                    "Simurail 采集板",
                    MonitorEquipmentBlock.Kind.SIMURAIL);

    private static DeviceType collector(String id, String title, MonitorEquipmentBlock.Kind kind) {
        return type(
                id,
                title,
                DeviceType.Role.EQUIPMENT,
                (uuid, data) -> new CollectorDevice(uuid, kind));
    }

    private static DeviceType type(
            String id,
            String title,
            DeviceType.Role role,
            java.util.function.BiFunction<
                            java.util.UUID, net.minecraft.nbt.CompoundTag, DeviceRuntime>
                    factory) {
        return DeviceType.register(
                new DeviceType(
                        ResourceLocation.fromNamespaceAndPath("kuayue", id), title, role, factory));
    }

    public static void initialize() {}
}
