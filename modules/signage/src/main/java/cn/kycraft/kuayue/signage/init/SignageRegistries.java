package cn.kycraft.kuayue.signage.init;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.signage.SignageModule;
import cn.kycraft.kuayue.signage.client.CarriageTypeSignScreen;
import cn.kycraft.kuayue.signage.client.LaqueredBoardScreen;
import cn.kycraft.kuayue.signage.client.SimpleSignScreen;
import cn.kycraft.kuayue.signage.menu.CarriageTypeSignMenu;
import cn.kycraft.kuayue.signage.menu.LaqueredBoardMenu;
import cn.kycraft.kuayue.signage.menu.SimpleSignMenu;
import cn.kycraft.kuayue.signage.network.LaqueredBoardUpdatePayload;
import cn.kycraft.lattice.registration.minecraft.creative_tab.CreativeTabReg;
import cn.kycraft.lattice.registration.minecraft.menu.MenuReg;
import cn.kycraft.lattice.registration.minecraft.payload.PayloadReg;
import cn.kycraft.lattice.registration.minecraft.payload.PayloadStage;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Core KasugaLibNext registries for the signage module:
 * creative tab, editor menus + screens, and C2S commit payload.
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

    private SignageRegistries() {
    }

    /**
     * Triggers static initialization so all KasugaLibNext registries (creative tab,
     * menus, screens, and payloads) attach to {@link SignageModule#REGISTRY_GROUP}.
     */
    public static void init() {
    }
}
