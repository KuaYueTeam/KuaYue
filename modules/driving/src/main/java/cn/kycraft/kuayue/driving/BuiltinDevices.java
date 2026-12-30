package cn.kycraft.kuayue.driving;

import net.minecraft.resources.ResourceLocation;

/** Each type contributes its own runtime. The carrier scanner has no type switches. */
public final class BuiltinDevices {
    private BuiltinDevices() {}

    public static final DeviceType LKJ_DISPLAY =
            DeviceType.register(new DeviceType(ResourceLocation.parse("kuayue:lkj_display"),
                    "LKJ2000 显示器", DeviceType.Role.INSTRUMENT, 1, LkjInstrument::new, true));
    public static final DeviceType CIR =
            DeviceType.register(new DeviceType(ResourceLocation.parse("kuayue:cir_radio"), "CIR",
                    DeviceType.Role.INSTRUMENT, 1, CirInstrument::new, true).onPowerLoss(CirInstrument::disconnected));
    public static final DeviceType HOST =
            type("lkj_host_board", "LKJ2000 监控主机", DeviceType.Role.EQUIPMENT, 2, HostDevice::new)
                    .onPowerLoss(LkjHostStorage::disconnected);
    public static final DeviceType GPS =
            type("gps2000_board", "创造模式 GPS 矫正机", DeviceType.Role.EQUIPMENT, 1,
                    (id, data) -> new GpsReceiver(id));
    public static final DeviceType CREATE =
            collector("create_collector_board", "Create 采集箱", MonitorEquipmentBlock.Kind.CREATE);
    public static final DeviceType LATTICE =
            collector("lattice_collector_board", "Lattice 采集箱", MonitorEquipmentBlock.Kind.LATTICE);
    public static final DeviceType LOCONAUTICS =
            collector(
                    "loconautics_collector_board",
                    "Loconautics 采集箱",
                    MonitorEquipmentBlock.Kind.LOCONAUTICS);
    public static final DeviceType SIMURAIL =
            collector(
                    "simurail_collector_board",
                    "Simurail 采集箱",
                    MonitorEquipmentBlock.Kind.SIMURAIL);

    public static final DeviceType CONTROLLER =
            type("locomotive_controller", "机车控制器", DeviceType.Role.MACHINERY, 1,
                    (id, data) -> new LocomotiveController());

    public static final DeviceType COMPRESSOR =
            type(
                    "air_compressor",
                    "空气压缩机",
                    DeviceType.Role.MACHINERY,
                    1,
                    (id, data) -> new AirMachine(id, true, data));
    public static final DeviceType BRAKE =
            type(
                    "air_brake",
                    "空气制动机",
                    DeviceType.Role.MACHINERY,
                    1,
                    (id, data) -> new AirMachine(id, false, data));

    private static DeviceType collector(String id, String title, MonitorEquipmentBlock.Kind kind) {
        return type(
                id,
                title,
                DeviceType.Role.EQUIPMENT,
                1,
                (uuid, data) -> new CollectorDevice(uuid, kind));
    }

    private static DeviceType type(
            String id,
            String title,
            DeviceType.Role role,
            int units,
            java.util.function.BiFunction<
                            java.util.UUID, net.minecraft.nbt.CompoundTag, DeviceRuntime>
                    factory) {
        return DeviceType.register(
                new DeviceType(
                        ResourceLocation.fromNamespaceAndPath("kuayue", id),
                        title,
                        role,
                        units,
                        factory));
    }

    public static void initialize() {}
}
