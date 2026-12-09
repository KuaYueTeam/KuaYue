package cn.kycraft.kuayue.coupling.conductor;

import cn.kycraft.kuayue.KuaYue;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

public final class CouplingBlockTags {

    public static final TagKey<Block> SIMPLE = tag("conductors/simple");
    public static final TagKey<Block> JAN = tag("conductors/jan");
    public static final TagKey<Block> LINK = tag("conductors/link");
    public static final TagKey<Block> SCREW_LINK = tag("conductors/screw_link");
    public static final TagKey<Block> LINKLESS = tag("conductors/linkless");

    private CouplingBlockTags() {}

    private static TagKey<Block> tag(String path) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, path));
    }
}
