package cn.kycraft.kuayue.creative;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.lattice.registration.minecraft.creative_tab.CreativeTabReg;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Shared creative tabs for KuaYue's general content and catering content.
 *
 * <p>Both tabs live on the mod registry root so core, tech-tree and provisions content can
 * target them without depending on each other.</p>
 */
public final class KuaYueCreativeTabs {

    public static final String MAIN_TITLE_KEY = "itemGroup.kuayue_main";
    public static final String DIET_TITLE_KEY = "itemGroup.kuayue_diet";

    /** General KuaYue content, such as the blueprint table. */
    public static final CreativeTabReg KUAYUE_MAIN_TAB = tab(
            "kuayue_main", MAIN_TITLE_KEY, "blueprint_table", "crafting_table");

    /** KuaYue catering content: meals, drinks and ingredients. */
    public static final CreativeTabReg KUAYUE_DIET_TAB = tab(
            "kuayue_diet", DIET_TITLE_KEY, "train_diet_1", "bread");

    private static CreativeTabReg tab(
            String id, String titleKey, String iconItemPath, String fallbackItemPath) {
        return new CreativeTabReg(id)
                .title(Component.translatable(titleKey))
                .icon(() -> {
                    Item item = BuiltInRegistries.ITEM.get(
                            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, iconItemPath));
                    if (item == null || item == net.minecraft.world.item.Items.AIR) {
                        item = BuiltInRegistries.ITEM.get(
                                ResourceLocation.withDefaultNamespace(fallbackItemPath));
                    }
                    return new ItemStack(item);
                })
                .setParent(KuaYue.REGISTRY);
    }

    private KuaYueCreativeTabs() {
    }

    /**
     * Triggers static initialization so both tabs attach to {@link KuaYue#REGISTRY}.
     */
    public static void init() {
    }
}
