package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.decorating.OverheadStateModel;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.wire.Allwires;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import com.simibubi.create.foundation.item.ItemDescription;
import net.createmod.catnip.lang.FontHelper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

/** Client-side Create descriptions for overhead wires and support structures. */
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
        boolean isMaterial = id.getNamespace().equals(KuaYue.MODID) &&
                (id.getPath().startsWith("weathering_resistant_steel_")
                        || id.getPath().equals("steel_string"));
        boolean isSupport = item instanceof BlockItem blockItem
                && (blockItem.getBlock() instanceof NormalOverheadSupportBlock
                    || blockItem.getBlock() instanceof cn.kycraft.kuayue.overhead_line.block.support.WeightUnitBlock
                    || blockItem.getBlock() instanceof OverheadStateModel);
        if (!isWire && !isSupport && !isMaterial) {
            return null;
        }

        // Let Create resolve translations lazily so language changes also update descriptions.
        return new OverheadTooltipModifier(item);
    }
}
