package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.wire.Allwires;
import com.simibubi.create.foundation.item.ItemDescription;
import net.createmod.catnip.lang.FontHelper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

/** Client-side Create descriptions for overhead wires and modelled supports. */
public final class OverheadTooltipModifier extends ItemDescription.Modifier {

    public OverheadTooltipModifier(Item item) {
        super(item, FontHelper.Palette.STANDARD_CREATE);
    }

    @Nullable
    public static OverheadTooltipModifier forItem(Item item) {
        var id = BuiltInRegistries.ITEM.getKey(item);
        if (!KuaYue.MODID.equals(id.getNamespace())) {
            return null;
        }

        boolean isWire = item instanceof Allwires;
        boolean isModelledSupport = item instanceof BlockItem blockItem
                && blockItem.getBlock() instanceof ModelledOverheadSupportBlock;
        if (!isWire && !isModelledSupport) {
            return null;
        }

        // Let Create resolve translations lazily so language changes also update descriptions.
        return new OverheadTooltipModifier(item);
    }
}
