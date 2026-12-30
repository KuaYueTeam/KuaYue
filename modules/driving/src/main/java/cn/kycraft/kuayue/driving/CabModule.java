package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.registration.train.CarriageSystemReg;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;

import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.*;

import java.util.List;

public final class CabModule {
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, "kuayue");
    /** Vanilla inventory interface for cabs, racks and standalone units. */
    public static final DeferredHolder<MenuType<?>, MenuType<EquipmentContainer>> EQUIPMENT =
            MENUS.register("equipment", () ->
                    net.neoforged.neoforge.common.extensions.IMenuTypeExtension.create(EquipmentContainer::new));
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("kuayue");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("kuayue");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "kuayue");
    public static final DeferredItem<Item> KEY =
            ITEMS.register("driver_key", () -> new Item(new Item.Properties().stacksTo(1)));
    public static final DeferredBlock<CabBlock> CAB =
            CabBlock.LAYOUT.block(BLOCKS,
                    "internal_combustion_drive_controller",
                    layout -> new CabBlock(BlockBehaviour.Properties.of().strength(2).noOcclusion()));
    public static final DeferredItem<BlockItem> CAB_ITEM = ITEMS.registerSimpleBlockItem(CAB);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CabBlockEntity>>
            CAB_ENTITY =
                    ENTITIES.register(
                            "internal_combustion_drive_controller",
                            () ->
                                    BlockEntityType.Builder.of(CabBlockEntity::new, CAB.get())
                                            .build(null));
    public static final DeferredBlock<DriverSeatBlock> SEAT =
            BLOCKS.register(
                    "double_driver_seat",
                    () ->
                            new DriverSeatBlock(
                                    BlockBehaviour.Properties.of().strength(2).noOcclusion()));
    public static final DeferredItem<BlockItem> SEAT_ITEM = ITEMS.registerSimpleBlockItem(SEAT);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DriverSeatBlockEntity>>
            SEAT_ENTITY =
                    ENTITIES.register(
                            "double_driver_seat",
                            () ->
                                    BlockEntityType.Builder.of(
                                                    DriverSeatBlockEntity::new, SEAT.get())
                                            .build(null));
    private static final DeferredRegister<EntityType<?>> RIDERS =
            DeferredRegister.create(Registries.ENTITY_TYPE, "kuayue");
    public static final DeferredHolder<EntityType<?>, EntityType<DriverSeatEntity>> SEAT_RIDER =
            RIDERS.register(
                    "driver_seat",
                    () ->
                            EntityType.Builder.<DriverSeatEntity>of(
                                            DriverSeatEntity::new, MobCategory.MISC)
                                    .sized(.25f, .35f)
                                    .clientTrackingRange(10)
                                    .build("kuayue:driver_seat"));
    public static final CarriageSystemReg<CabDevice> DEVICE =
            CarriageSystemReg.create(ResourceLocation.parse("kuayue:driving_cabs"), CabDevice::new);

    public static void register(IEventBus bus) {
        for (var key : List.of("internal_combustion_drive_controller", "double_driver_seat")) {
            var id = ResourceLocation.fromNamespaceAndPath("kuayue", key);
            cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:block", id);
            cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:item", id);
            cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:block_entity_type", id);
        }
        cn.kycraft.kuayue.KuaYue.reserveClaim(
                "minecraft:entity_type",
                ResourceLocation.fromNamespaceAndPath("kuayue", "driver_seat"));
        cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:item", KEY.getId());
        cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:menu", EQUIPMENT.getId());
        MENUS.register(bus);
        MonitorModule.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        RIDERS.register(bus);
        bus.addListener(CabPackets::register);
        bus.addListener(cn.kycraft.kuayue.driving.workspace.LkjWorkspaceMenu::packets);
        bus.addListener(EquipmentPackets::register);
        bus.addListener(
                (BuildCreativeModeTabContentsEvent e) -> {
                    if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
                        e.accept(CAB_ITEM);
                        e.accept(KEY);
                        e.accept(SEAT_ITEM);
                    }
                });
        bus.addListener(
                (FMLCommonSetupEvent e) ->
                        e.enqueueWork(
                                () -> {
                                    MountedCabDevices.TYPE.register(false);
                                    DEVICE.register(true);
                                    MovementBehaviour.REGISTRY.register(
                                            CAB.get(), new CabMovement());
                                    com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour.REGISTRY
                                            .register(CAB.get(), new EquipmentInteraction());
                                    MovementBehaviour.REGISTRY.register(
                                            SEAT.get(), new DriverSeatMovement());
                                    CabMenu.register();
                                    EquipmentMenu.register();
                                    cn.kycraft.kuayue.driving.workspace.LkjWorkspaceMenu.register();
                                }));
        NeoForge.EVENT_BUS.addListener(CommissioningCommands::register);
        NeoForge.EVENT_BUS.addListener(EquipmentMenu::tick);
        NeoForge.EVENT_BUS.addListener(LkjMaintenance::tickAll);
        NeoForge.EVENT_BUS.addListener(LkjMaintenance::stopped);
        NeoForge.EVENT_BUS.addListener(cn.kycraft.kuayue.driving.workspace.LkjWorkspaceMenu::tick);
        NeoForge.EVENT_BUS.addListener(cn.kycraft.kuayue.driving.workspace.LkjWorkspaceMenu::stopped);
        NeoForge.EVENT_BUS.addListener(CabMenu::tick);
        NeoForge.EVENT_BUS.addListener(CabMenu::closed);
        NeoForge.EVENT_BUS.addListener(CabMenu::loggedOut);
    }
}
