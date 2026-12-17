package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Explicit display-letter families: the legacy b/b2 registry IDs are the D-type hangers. */
public final class HangerCatalog {
    public record Variant(String family, String code, ResourceLocation blockId) {
        public Block block() { return BuiltInRegistries.BLOCK.get(blockId); }
        public ModelledOverheadSupportBlock support() {
            if (block() instanceof ModelledOverheadSupportBlock support) return support;
            throw new IllegalStateException("Hanger is not registered: " + blockId);
        }
    }
    private static ResourceLocation id(String suffix) {
        return ResourceLocation.fromNamespaceAndPath("kuayue", "overhead_line_support_" + suffix);
    }
    public static final List<Variant> VARIANTS = List.of(
            new Variant("A", "A1", id("a1")), new Variant("A", "A2", id("a2")),
            new Variant("D", "D1", id("b")), new Variant("D", "D2", id("b2")));

    private HangerCatalog() {}

    public static @Nullable Variant find(ResourceLocation blockId) {
        for (var variant : VARIANTS) if (variant.blockId().equals(blockId)) return variant;
        if (BuiltInRegistries.BLOCK.get(blockId) instanceof ModelledOverheadSupportBlock support) {
            var rig = HangerRig.forModel(support.model());
            if (rig != null) return new Variant(rig.code(), rig.code(), blockId);
        }
        return null;
    }
    public static @Nullable Variant find(BlockState state) {
        return find(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }
    public static List<Variant> family(String family) {
        return VARIANTS.stream().filter(value -> value.family().equals(family))
                .filter(value -> BuiltInRegistries.BLOCK.containsKey(value.blockId())).toList();
    }
    public static boolean sameFamily(ResourceLocation first, ResourceLocation second) {
        Variant a = find(first), b = find(second);
        return a != null && b != null && a.family().equals(b.family());
    }
}
