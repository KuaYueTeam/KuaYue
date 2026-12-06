package cn.kycraft.kuayue.signage.init;

import cn.kycraft.kuayue.KuaYue;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/**
 * Block tags used by signage triggers to identify valid train panel surfaces.
 */
public final class SignageTags {

    public static final TagKey<Block> BOTTOM_PANEL = TagKey.create(
            Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "panel/bottom_panel")
    );

    public static final TagKey<Block> UPPER_PANEL = TagKey.create(
            Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "panel/upper_panel")
    );

    public static final TagKey<Block> FLOOR = TagKey.create(
            Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "panel/floor")
    );

    private SignageTags() {
    }
}
