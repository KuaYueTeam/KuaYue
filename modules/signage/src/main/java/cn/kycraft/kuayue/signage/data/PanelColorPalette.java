package cn.kycraft.kuayue.signage.data;

import cn.kycraft.kuayue.KuaYue;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Locale;

/**
 * Resolves default signage color and carriage model code (e.g. {@code 25G}, {@code 25K}, {@code 25T})
 * from a train panel's block tag or registry path fallback.
 */
public final class PanelColorPalette {

    public record SeriesDefaults(int color, String modelCode) {
    }

    public static final int COLOR_22_YELLOW = 0xFFFF01;
    public static final int COLOR_25B_YELLOW = 0xFFFF00;
    public static final int COLOR_25G_RED = 0xE82E18;
    public static final int COLOR_25K_BLUE = 0x0056CC;
    public static final int COLOR_25Z_BLUE = 0x60A0B0;
    public static final int COLOR_25T_BLUE = 0x072576;
    public static final int COLOR_CM1_BLUE = 0x2B4CA1;
    public static final int COLOR_FREIGHT_WHITE = 0xFFFFFF;

    public static final TagKey<Block> TAG_C25B = tag("panel/c25b");
    public static final TagKey<Block> TAG_C25G = tag("panel/c25g");
    public static final TagKey<Block> TAG_C25K = tag("panel/c25k");
    public static final TagKey<Block> TAG_C25Z = tag("panel/c25z");
    public static final TagKey<Block> TAG_C25T = tag("panel/c25t");
    public static final TagKey<Block> TAG_CM1 = tag("panel/cm1");
    public static final TagKey<Block> TAG_FREIGHT = tag("panel/c_freight");

    private PanelColorPalette() {
    }

    private static TagKey<Block> tag(String path) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, path));
    }

    public static SeriesDefaults resolve(BlockState state) {
        if (state == null) {
            return new SeriesDefaults(COLOR_25B_YELLOW, "25B");
        }
        if (state.is(TAG_C25G)) return new SeriesDefaults(COLOR_25G_RED, "25G");
        if (state.is(TAG_C25K)) return new SeriesDefaults(COLOR_25K_BLUE, "25K");
        if (state.is(TAG_C25Z)) return new SeriesDefaults(COLOR_25Z_BLUE, "25Z");
        if (state.is(TAG_C25T)) return new SeriesDefaults(COLOR_25T_BLUE, "25T");
        if (state.is(TAG_CM1)) return new SeriesDefaults(COLOR_CM1_BLUE, "CM1");
        if (state.is(TAG_FREIGHT)) return new SeriesDefaults(COLOR_FREIGHT_WHITE, "C70");
        if (state.is(TAG_C25B)) return new SeriesDefaults(COLOR_25B_YELLOW, "25B");

        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return resolveByPath(path);
    }

    public static SeriesDefaults resolveByPath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return new SeriesDefaults(COLOR_25B_YELLOW, "25B");
        }
        String path = rawPath.toLowerCase(Locale.ROOT);
        if (path.contains("25g")) return new SeriesDefaults(COLOR_25G_RED, "25G");
        if (path.contains("25k")) return new SeriesDefaults(COLOR_25K_BLUE, "25K");
        if (path.contains("25z")) return new SeriesDefaults(COLOR_25Z_BLUE, "25Z");
        if (path.contains("25t")) return new SeriesDefaults(COLOR_25T_BLUE, "25T");
        if (path.contains("25b")) return new SeriesDefaults(COLOR_25B_YELLOW, "25B");
        if (path.contains("cm1") || path.contains("_m1") || path.startsWith("m1_")) return new SeriesDefaults(COLOR_CM1_BLUE, "CM1");
        if (path.contains("nx70")) return new SeriesDefaults(COLOR_FREIGHT_WHITE, "NX70");
        if (path.contains("c70") || path.contains("freight")) return new SeriesDefaults(COLOR_FREIGHT_WHITE, "C70");
        if (path.contains("22")) return new SeriesDefaults(COLOR_22_YELLOW, "22");
        return new SeriesDefaults(COLOR_25B_YELLOW, "25B");
    }
}
