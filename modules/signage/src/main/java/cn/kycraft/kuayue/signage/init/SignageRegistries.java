package cn.kycraft.kuayue.signage.init;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.signage.SignageModule;
import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import cn.kycraft.kuayue.signage.client.CarriageTypeSignScreen;
import cn.kycraft.kuayue.signage.client.LaqueredBoardScreen;
import cn.kycraft.kuayue.signage.client.SimpleSignScreen;
import cn.kycraft.kuayue.signage.client.renderer.EditablePanelBlockEntityRenderer;
import cn.kycraft.kuayue.signage.menu.CarriageTypeSignMenu;
import cn.kycraft.kuayue.signage.menu.LaqueredBoardMenu;
import cn.kycraft.kuayue.signage.menu.SimpleSignMenu;
import cn.kycraft.kuayue.signage.network.LaqueredBoardUpdatePayload;
import lib.kasuga.registration.minecraft.block_entity.BlockEntityReg;
import lib.kasuga.registration.minecraft.block_entity.BlockEntityRendererReg;
import lib.kasuga.registration.minecraft.creative_tab.CreativeTabReg;
import lib.kasuga.registration.minecraft.menu.MenuReg;
import lib.kasuga.registration.minecraft.payload.PayloadReg;
import lib.kasuga.registration.minecraft.payload.PayloadStage;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BlockEntityTypeAddBlocksEvent;

/**
 * Core KasugaLibNext registries for the signage module:
 * creative tab, editable panel block entity + renderer, menus + screens, and C2S payload.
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
                    .validBlocks((id, block) -> block instanceof TrainPanelBlock)
                    .setParent(SignageModule.REGISTRY_GROUP);

    public static final BlockEntityRendererReg<EditablePanelBlockEntity> EDITABLE_PANEL_RENDERER =
            new BlockEntityRendererReg<EditablePanelBlockEntity>(() -> EditablePanelBlockEntityRenderer::new)
                    .withBlockEntity(EDITABLE_PANEL_BE::getEntry)
                    .setParent(EDITABLE_PANEL_BE);

    public static final MenuReg<LaqueredBoardMenu, LaqueredBoardScreen> LAQUERED_BOARD_MENU =
            new MenuReg<LaqueredBoardMenu, LaqueredBoardScreen>(
                    "laquered_board",
                    LaqueredBoardMenu::new,
                    () -> LaqueredBoardScreen::new
            ).setParent(SignageModule.REGISTRY_GROUP);

    public static final MenuReg<CarriageTypeSignMenu, CarriageTypeSignScreen> CARRIAGE_TYPE_MENU =
            new MenuReg<CarriageTypeSignMenu, CarriageTypeSignScreen>(
                    "carriage_type_sign",
                    CarriageTypeSignMenu::new,
                    () -> CarriageTypeSignScreen::new
            ).setParent(SignageModule.REGISTRY_GROUP);

    public static final MenuReg<SimpleSignMenu, SimpleSignScreen> SIMPLE_SIGN_MENU =
            new MenuReg<SimpleSignMenu, SimpleSignScreen>(
                    "simple_sign",
                    SimpleSignMenu::new,
                    () -> SimpleSignScreen::new
            ).setParent(SignageModule.REGISTRY_GROUP);

    public static final PayloadReg<LaqueredBoardUpdatePayload> LAQUERED_BOARD_UPDATE_PAYLOAD =
            new PayloadReg<>("laquered_board_update", LaqueredBoardUpdatePayload.STREAM_CODEC)
                    .stage(PayloadStage.PLAY)
                    .server(() -> LaqueredBoardUpdatePayload::handleOnServer)
                    .setParent(SignageModule.REGISTRY_GROUP);

    private static boolean initialized;

    private SignageRegistries() {
    }

    public static synchronized void init(IEventBus modEventBus) {
        if (initialized) {
            return;
        }
        initialized = true;
        // BlockEntityTypeAddBlocksEvent fires after all data-driven TrainPanelBlocks are registered,
        // ensuring BlockEntityType#isValid(state) passes during Create contraption assembly/disassembly.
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
