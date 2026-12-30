package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.device.CarriageDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.registration.train.CarriageSystemReg;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceReg;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.List;

/** Registration entry point. Only scanned host blocks count as installed monitors. */
public final class MonitorModule {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("kuayue");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("kuayue");
    static final net.neoforged.neoforge.registries.DeferredItem<CarriageScale> CARRIAGE_SCALE =
            ITEMS.register("carriage_scale", CarriageScale::new);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "kuayue");
    private static final List<DeferredHolder<net.minecraft.world.item.Item, ? extends BlockItem>>
            EQUIPMENT_ITEMS = new ArrayList<>();

    public static final net.neoforged.neoforge.registries.DeferredItem<
                    cn.kycraft.kuayue.driving.card.LkjCardItem>
            LKJ_CARD =
                    ITEMS.register(
                            "lkj_ic_card",
                            () ->
                                    new cn.kycraft.kuayue.driving.card.LkjCardItem(
                                            new Item.Properties().stacksTo(1)));
    public static final DeferredBlock<EquipmentCabinetBlock> CABINET =
            EquipmentCabinetBlock.LAYOUT.block(
                    BLOCKS,
                    "equipment_cabinet",
                    layout ->
                            new EquipmentCabinetBlock(BlockBehaviour.Properties.of().strength(3)));
    public static final net.neoforged.neoforge.registries.DeferredItem<BlockItem> CABINET_ITEM =
            ITEMS.register(
                    "equipment_cabinet",
                    () -> new BlockItem(CABINET.get(), new Item.Properties().stacksTo(1)));
    public static final DeferredHolder<
                    BlockEntityType<?>, BlockEntityType<EquipmentCabinetBlockEntity>>
            CABINET_ENTITY =
                    ENTITIES.register(
                            "equipment_cabinet",
                            () ->
                                    BlockEntityType.Builder.of(
                                                    EquipmentCabinetBlockEntity::new, CABINET.get())
                                            .build(null));

    private static final List<net.neoforged.neoforge.registries.DeferredItem<DeviceReg.Portable>>
            DEVICE_ITEMS = new ArrayList<>();

    private static net.neoforged.neoforge.registries.DeferredItem<DeviceReg.Portable> device(
            DeviceType type) {
        var item = type.item(ITEMS);
        DEVICE_ITEMS.add(item);
        return item;
    }

    public static final net.neoforged.neoforge.registries.DeferredItem<DeviceReg.Portable>
            LKJ_DISPLAY = device(BuiltinDevices.LKJ_DISPLAY),
            CIR = device(BuiltinDevices.CIR),
            HOST_BOARD = device(BuiltinDevices.HOST),
            GPS_BOARD = device(BuiltinDevices.GPS),
            CREATE_BOARD = device(BuiltinDevices.CREATE),
            LATTICE_BOARD = device(BuiltinDevices.LATTICE),
            LOCONAUTICS_BOARD = device(BuiltinDevices.LOCONAUTICS),
            SIMURAIL_BOARD = device(BuiltinDevices.SIMURAIL);

    private static DeferredBlock<AirMachineBlock> machine(DeviceType type) {
        String id = type.id().getPath();
        var block = DeviceContainerReg.standalone(type).block(BLOCKS, id, AirMachineBlock::new);
        EQUIPMENT_ITEMS.add(type.blockItem(ITEMS, id, block));
        return block;
    }

    public static final DeferredBlock<AirMachineBlock> CONTROLLER = machine(BuiltinDevices.CONTROLLER);
    public static final DeferredBlock<AirMachineBlock> COMPRESSOR =
            machine(BuiltinDevices.COMPRESSOR);
    public static final DeferredBlock<AirMachineBlock> BRAKE = machine(BuiltinDevices.BRAKE);
    public static final DeferredBlock<MonitorEquipmentBlock> HOST =
            block("lkj_monitor_host", MonitorEquipmentBlock.Kind.HOST);
    public static final DeferredBlock<MonitorEquipmentBlock> GPS =
            block("gps2000_receiver", MonitorEquipmentBlock.Kind.GPS);
    public static final DeferredBlock<MonitorEquipmentBlock> CREATE_BOX =
            block("create_signal_collector", MonitorEquipmentBlock.Kind.CREATE);
    public static final DeferredBlock<MonitorEquipmentBlock> LATTICE_BOX =
            block("lattice_signal_collector", MonitorEquipmentBlock.Kind.LATTICE);
    public static final DeferredBlock<MonitorEquipmentBlock> LOCONAUTICS_BOX =
            block("loconautics_signal_collector", MonitorEquipmentBlock.Kind.LOCONAUTICS);
    public static final DeferredBlock<MonitorEquipmentBlock> SIMURAIL_BOX =
            block("simurail_signal_collector", MonitorEquipmentBlock.Kind.SIMURAIL);
    public static final DeferredHolder<
                    BlockEntityType<?>, BlockEntityType<MonitorEquipmentBlockEntity>>
            BLOCK_ENTITY =
                    ENTITIES.register(
                            "monitor_equipment",
                            () ->
                                    BlockEntityType.Builder.of(
                                                    MonitorEquipmentBlockEntity::new,
                                                    HOST.get(),
                                                    GPS.get(),
                                                    CREATE_BOX.get(),
                                                    LATTICE_BOX.get(),
                                                    LOCONAUTICS_BOX.get(),
                                                    CONTROLLER.get(),
                                                    COMPRESSOR.get(),
                                                    BRAKE.get(),
                                                    SIMURAIL_BOX.get())
                                            .build(null));
    public static final CarriageSystemReg<MonitorDeviceSystem> DEVICE =
            CarriageSystemReg.create(
                    ResourceLocation.parse("kuayue:monitor_equipment"), MonitorDeviceSystem::new);

    private MonitorModule() {}

    private static DeferredBlock<MonitorEquipmentBlock> block(
            String id, MonitorEquipmentBlock.Kind kind) {
        var type =
                switch (kind) {
                    case HOST -> BuiltinDevices.HOST;
                    case GPS -> BuiltinDevices.GPS;
                    case CREATE -> BuiltinDevices.CREATE;
                    case LATTICE -> BuiltinDevices.LATTICE;
                    case LOCONAUTICS -> BuiltinDevices.LOCONAUTICS;
                    case SIMURAIL -> BuiltinDevices.SIMURAIL;
                };
        var block =
                DeviceContainerReg.standalone(type)
                        .block(
                                BLOCKS,
                                id,
                                layout ->
                                        new MonitorEquipmentBlock(
                                                BlockBehaviour.Properties.of().strength(2),
                                                kind,
                                                layout));
        EQUIPMENT_ITEMS.add(type.blockItem(ITEMS, id, block));
        return block;
    }

    static Item boardReplacement(String id) {
        return switch (id) {
            case "kuayue:lkj_host_board" -> HOST.get().asItem();
            case "kuayue:gps2000_board" -> GPS.get().asItem();
            case "kuayue:create_collector_board" -> CREATE_BOX.get().asItem();
            case "kuayue:lattice_collector_board" -> LATTICE_BOX.get().asItem();
            case "kuayue:loconautics_collector_board" -> LOCONAUTICS_BOX.get().asItem();
            case "kuayue:simurail_collector_board" -> SIMURAIL_BOX.get().asItem();
            default -> null;
        };
    }

    public static void register(IEventBus bus) {
        cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:item", CARRIAGE_SCALE.getId());
        cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:item", LKJ_CARD.getId());
        cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:block", CABINET.getId());
        cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:item", CABINET_ITEM.getId());
        cn.kycraft.kuayue.KuaYue.reserveClaim(
                "minecraft:block_entity_type", CABINET_ENTITY.getId());
        cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:block_entity_type", BLOCK_ENTITY.getId());
        DEVICE_ITEMS.forEach(
                item -> cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:item", item.getId()));
        EQUIPMENT_ITEMS.forEach(
                item -> {
                    cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:block", item.getId());
                    cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:item", item.getId());
                });
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(
                (BuildCreativeModeTabContentsEvent event) -> {
                    if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
                        event.accept(LKJ_DISPLAY);
                        event.accept(CIR);
                        EQUIPMENT_ITEMS.forEach(item -> event.accept(item.get()));
                        event.accept(CABINET_ITEM);
                        event.accept(LKJ_CARD);
                        event.accept(CARRIAGE_SCALE);
                    }
                });
        bus.addListener(
                (FMLCommonSetupEvent event) ->
                        event.enqueueWork(
                                () -> {
                                    DEVICE.register(true);
                                    cn.kycraft.kuayue.spi.coupling.TrainDisassembleHook.register(
                                            train -> {
                                                var manager = TrainDeviceManager.getManager(train);
                                                if (manager != null) {
                                                    int index = 0;
                                                    for (var cds : manager.carriages()) {
                                                        index++;
                                                        var system = cds.getSystem(DEVICE);
                                                        if (system == null) continue;
                                                        var reason = system.prepareDisassembly();
                                                        if (!reason.isEmpty()) return "第 " + index + " 车 " + reason;
                                                    }
                                                }
                                                return "";
                                            });
                                }));
        bus.addListener(
                (FMLCommonSetupEvent event) ->
                        event.enqueueWork(
                                () -> {
                                    for (var block :
                                            java.util.List.of(
                                                    CABINET.get(),
                                                    HOST.get(),
                                                    GPS.get(),
                                                    CREATE_BOX.get(),
                                                    LATTICE_BOX.get(),
                                                    LOCONAUTICS_BOX.get(),
                                                    CONTROLLER.get(),
                                                    COMPRESSOR.get(),
                                                    BRAKE.get(),
                                                    SIMURAIL_BOX.get())) {
                                        com.simibubi.create.api.behaviour.movement.MovementBehaviour
                                                .REGISTRY
                                                .register(block, new EquipmentMovement());
                                        com.simibubi.create.api.behaviour.interaction
                                                .MovingInteractionBehaviour.REGISTRY
                                                .register(block, new EquipmentInteraction());
                                    }
                                }));
    }

    public static LkjMonitorHost getHost(
            CarriageDeviceManager manager, java.util.UUID carriageId, java.util.UUID hostId) {
        var system = manager == null ? null : manager.getSystem(DEVICE);
        return system == null ? null : system.host(carriageId, hostId);
    }

    public static List<LkjMonitorHost> hosts(
            CarriageDeviceManager manager, java.util.UUID carriageId) {
        var system = manager == null ? null : manager.getSystem(DEVICE);
        return system == null ? List.of() : system.hosts(carriageId);
    }
}
