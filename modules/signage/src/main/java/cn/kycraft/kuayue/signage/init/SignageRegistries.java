package cn.kycraft.kuayue.signage.init;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.signage.SignageModule;
import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import cn.kycraft.kuayue.signage.menu.LaqueredBoardMenu;
import lib.kasuga.registration.minecraft.block_entity.BlockEntityReg;
import lib.kasuga.registration.minecraft.creative_tab.CreativeTabReg;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.BlockEntityTypeAddBlocksEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Core registries for the signage module: creative tab, editable panel block entity, and menu types.
 */
public final class SignageRegistries {

    public static final ResourceLocation LAQUERED_BOARD_ITEM_ID =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "laquered_board_item");
    public static final ResourceLocation COLORED_BRUSH_ITEM_ID =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "colored_brush");
    public static final ResourceLocation STICKER_ITEM_ID =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "sticker");

    public static final CreativeTabReg SIGNAGE_TAB = new CreativeTabReg("signage_tab")
            .title(Component.translatable("itemGroup.kuayue.signage_tab"))
            .icon(() -> {
                Item item = BuiltInRegistries.ITEM.get(LAQUERED_BOARD_ITEM_ID);
                return new ItemStack(item == Items.AIR ? Items.OAK_SIGN : item);
            })
            .setParent(SignageModule.REGISTRY_GROUP);

    public static final BlockEntityReg<EditablePanelBlockEntity> EDITABLE_PANEL_BE =
            BlockEntityReg.of("editable_panel", EditablePanelBlockEntity::new)
                    .setParent(SignageModule.REGISTRY_GROUP);

    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, KuaYue.MODID);

    public static final DeferredHolder<MenuType<?>, MenuType<LaqueredBoardMenu>> LAQUERED_BOARD_MENU =
            MENUS.register("laquered_board", () -> IMenuTypeExtension.create(LaqueredBoardMenu::new));

    private static boolean initialized;

    private SignageRegistries() {
    }

    public static synchronized void init(IEventBus modEventBus) {
        if (initialized) {
            return;
        }
        initialized = true;
        MENUS.register(modEventBus);
        modEventBus.addListener(SignageRegistries::onAddBlockEntityBlocks);
    }

    private static void onAddBlockEntityBlocks(BlockEntityTypeAddBlocksEvent event) {
        Block[] panels = BuiltInRegistries.BLOCK.stream()
                .filter(block -> block instanceof TrainPanelBlock)
                .toArray(Block[]::new);
        if (panels.length > 0) {
            event.modify(EDITABLE_PANEL_BE.getEntry(), panels);
        }
    }
}
