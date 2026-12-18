package cn.kycraft.kuayue.signage.init;

import cn.kycraft.kuayue.signage.item.ColoredBrushItem;
import cn.kycraft.kuayue.signage.item.LaqueredBoardItem;
import cn.kycraft.kuayue.signage.item.StickerItem;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.factory.FactoryRegistry;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import net.minecraft.world.item.Item;

import java.util.function.Function;

/**
 * Data-driven item factory registrations for {@code data/kuayue/lattice_content/signage.json}.
 */
public final class SignageFactories {

    public static final String LAQUERED_BOARD_ITEM = "laquered_board_item";
    public static final String COLORED_BRUSH_ITEM = "colored_brush_item";
    public static final String STICKER_ITEM = "sticker_item";

    private static boolean registered;

    private SignageFactories() {
    }

    @SuppressWarnings("unchecked")
    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;

        FactoryRegistry.registerItem(LAQUERED_BOARD_ITEM, (id, params) -> {
            ItemReg<LaqueredBoardItem> reg = ItemReg.of(id,
                    (Function<Item.Properties, LaqueredBoardItem>) LaqueredBoardItem::new);
            return (Reg<ItemReg<?>, Item>) (Reg<?, ?>) reg;
        });

        FactoryRegistry.registerItem(COLORED_BRUSH_ITEM, (id, params) -> {
            ItemReg<ColoredBrushItem> reg = ItemReg.of(id,
                    (Function<Item.Properties, ColoredBrushItem>) ColoredBrushItem::new);
            return (Reg<ItemReg<?>, Item>) (Reg<?, ?>) reg;
        });

        FactoryRegistry.registerItem(STICKER_ITEM, (id, params) -> {
            ItemReg<StickerItem> reg = ItemReg.of(id,
                    (Function<Item.Properties, StickerItem>) StickerItem::new);
            return (Reg<ItemReg<?>, Item>) (Reg<?, ?>) reg;
        });
    }
}
