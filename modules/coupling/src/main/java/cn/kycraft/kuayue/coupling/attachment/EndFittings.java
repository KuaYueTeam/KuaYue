package cn.kycraft.kuayue.coupling.attachment;

import cn.kycraft.kuayue.KuaYue;

import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.registries.*;

import java.util.*;

public final class EndFittings {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("kuayue");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("kuayue");
    public static final DeferredItem<net.minecraft.world.item.Item> TESTER =
            ITEMS.registerSimpleItem(
                    "vehicle_tester", new net.minecraft.world.item.Item.Properties().stacksTo(1));
    public static final DeferredItem<net.minecraft.world.item.Item> CABLE =
            ITEMS.registerSimpleItem(
                    "connector_cable", new net.minecraft.world.item.Item.Properties());
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "kuayue");
    private static final List<DeferredBlock<EndFittingBlock>> TYPES = new ArrayList<>();
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FittingEntity>> ENTITY =
            ENTITIES.register(
                    "end_fitting",
                    () ->
                            BlockEntityType.Builder.of(
                                            FittingEntity::new,
                                            TYPES.stream()
                                                    .map(DeferredBlock::get)
                                                    .toArray(EndFittingBlock[]::new))
                                    .build(null));

    public static void register(IEventBus bus) {
        KuaYue.reserveClaim("minecraft:item", CABLE.getId());
        KuaYue.reserveClaim("minecraft:item", TESTER.getId());
        for (var line : TrainLine.types()) {
            if (!line.id().getNamespace().equals(KuaYue.MODID)) continue;
            String name = line.id().getPath();
            var block = BLOCKS.register(name, () -> new EndFittingBlock(line));
            TYPES.add(block);
            ITEMS.register(name, () -> new EndFittingItem(block.get(), false));
            ITEMS.register(name + "_pair", () -> new EndFittingItem(block.get(), true));
            KuaYue.reserveClaim("minecraft:block", block.getId());
            KuaYue.reserveClaim("minecraft:item", block.getId());
            KuaYue.reserveClaim("minecraft:item", block.getId().withSuffix("_pair"));
        }
        KuaYue.reserveClaim("minecraft:block_entity_type", ENTITY.getId());
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock
                                event) -> {
                    if (event.getItemStack().getItem() instanceof EndFittingItem) {
                        event.setUseBlock(TriState.FALSE);
                    } else if (event.getUseBlock() == TriState.DEFAULT
                            && event.getEntity().isShiftKeyDown()
                            && event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND
                            && PortInteraction.accepts(event.getItemStack())
                            && event.getLevel().getBlockState(event.getPos()).getBlock()
                                    instanceof EndFittingBlock fitting
                            && !fitting.line.mechanical()) {
                        // An item in either hand normally makes sneaking bypass the block.
                        event.setUseBlock(TriState.TRUE);
                    }
                });
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(
                (BuildCreativeModeTabContentsEvent event) -> {
                    if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES)
                        ITEMS.getEntries().forEach(holder -> event.accept(holder.get()));
                });
        bus.addListener(
                (FMLCommonSetupEvent event) ->
                        event.enqueueWork(
                                () -> {
                                    for (var block : TYPES)
                                        if (!block.get().line.mechanical())
                                            MovingInteractionBehaviour.REGISTRY.register(
                                                    block.get(), new PortInteraction());
                                }));
    }

    private EndFittings() {}
}
