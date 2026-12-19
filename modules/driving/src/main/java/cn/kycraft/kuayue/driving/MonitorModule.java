package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceRegistry;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystemType;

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
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "kuayue");
    private static final List<DeferredHolder<net.minecraft.world.item.Item, BlockItem>>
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
            BLOCKS.register(
                    "equipment_cabinet",
                    () -> new EquipmentCabinetBlock(BlockBehaviour.Properties.of().strength(3)));
    public static final net.neoforged.neoforge.registries.DeferredItem<BlockItem> CABINET_ITEM =
            ITEMS.registerSimpleBlockItem(CABINET);
    public static final DeferredHolder<
                    BlockEntityType<?>, BlockEntityType<EquipmentCabinetBlockEntity>>
            CABINET_ENTITY =
                    ENTITIES.register(
                            "equipment_cabinet",
                            () ->
                                    BlockEntityType.Builder.of(
                                                    EquipmentCabinetBlockEntity::new, CABINET.get())
                                            .build(null));

    private static final List<net.neoforged.neoforge.registries.DeferredItem<DeviceItem>>
            DEVICE_ITEMS = new ArrayList<>();

    private static net.neoforged.neoforge.registries.DeferredItem<DeviceItem> device(
            DeviceType type) {
        var item =
                ITEMS.register(
                        type.id().getPath(), () -> new DeviceItem(new Item.Properties(), type));
        DEVICE_ITEMS.add(item);
        return item;
    }

    public static final net.neoforged.neoforge.registries.DeferredItem<DeviceItem>
            LKJ_DISPLAY = device(BuiltinDevices.LKJ_DISPLAY),
            CIR = device(BuiltinDevices.CIR),
            HOST_BOARD = device(BuiltinDevices.HOST),
            CREATE_BOARD = device(BuiltinDevices.CREATE),
            LATTICE_BOARD = device(BuiltinDevices.LATTICE),
            LOCONAUTICS_BOARD = device(BuiltinDevices.LOCONAUTICS),
            SIMURAIL_BOARD = device(BuiltinDevices.SIMURAIL);

    public static final DeferredBlock<MonitorEquipmentBlock> HOST =
            block("lkj_monitor_host", MonitorEquipmentBlock.Kind.HOST);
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
                                                    CREATE_BOX.get(),
                                                    LATTICE_BOX.get(),
                                                    LOCONAUTICS_BOX.get(),
                                                    SIMURAIL_BOX.get())
                                            .build(null));
    public static final TrainDeviceSystemType<MonitorDeviceSystem> DEVICE =
            new TrainDeviceSystemType<>(MonitorDeviceSystem::new);

    private MonitorModule() {}

    private static DeferredBlock<MonitorEquipmentBlock> block(
            String id, MonitorEquipmentBlock.Kind kind) {
        var block =
                BLOCKS.register(
                        id,
                        () ->
                                new MonitorEquipmentBlock(
                                        BlockBehaviour.Properties.of().strength(2), kind));
        EQUIPMENT_ITEMS.add(ITEMS.registerSimpleBlockItem(block));
        return block;
    }

    public static void register(IEventBus bus) {
        cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:item", LKJ_CARD.getId());
        cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:block", CABINET.getId());
        cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:item", CABINET_ITEM.getId());
        cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:block_entity_type", CABINET_ENTITY.getId());
        cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:block_entity_type", BLOCK_ENTITY.getId());
        DEVICE_ITEMS.forEach(item -> cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:item", item.getId()));
        EQUIPMENT_ITEMS.forEach(item -> {
            cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:block", item.getId());
            cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:item", item.getId());
        });
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(
                (BuildCreativeModeTabContentsEvent event) -> {
                    if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
                        DEVICE_ITEMS.forEach(item -> event.accept(item.get()));
                        EQUIPMENT_ITEMS.forEach(item -> event.accept(item.get()));
                        event.accept(CABINET_ITEM);
                        event.accept(LKJ_CARD);
                    }
                });
        bus.addListener(
                (FMLCommonSetupEvent event) ->
                        event.enqueueWork(
                                () -> {
                                    TrainDeviceRegistry.register(
                                            ResourceLocation.parse("kuayue:monitor_equipment"),
                                            DEVICE,
                                            true);
                                    cn.kycraft.kuayue.spi.coupling.TrainDisassembleHook.register(
                                            train -> {
                                                var manager = TrainDeviceManager.getManager(train);
                                                if (manager != null) {
                                                    var system = manager.getSystem(DEVICE);
                                                    if (system != null) system.flushAll();
                                                }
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
                                                    CREATE_BOX.get(),
                                                    LATTICE_BOX.get(),
                                                    LOCONAUTICS_BOX.get(),
                                                    SIMURAIL_BOX.get()))
                                        com.simibubi.create.api.behaviour.movement.MovementBehaviour
                                                .REGISTRY
                                                .register(block, new EquipmentMovement());
                                }));
    }

    public static LkjMonitorHost getHost(
            TrainDeviceManager manager, java.util.UUID carriageId, java.util.UUID hostId) {
        var system = manager == null ? null : manager.getSystem(DEVICE);
        return system == null ? null : system.host(carriageId, hostId);
    }

    public static List<LkjMonitorHost> hosts(
            TrainDeviceManager manager, java.util.UUID carriageId) {
        var system = manager == null ? null : manager.getSystem(DEVICE);
        return system == null ? List.of() : system.hosts(carriageId);
    }
}
