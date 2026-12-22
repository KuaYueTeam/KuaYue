package cn.kycraft.kuayue.parts.running_gear;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.parts.KuaYueTrainPanelModule;
import io.micronaut.context.annotation.Context;
import cn.kycraft.lattice.registration.minecraft.creative_tab.CreativeTabReg;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Creative tabs supplied by the required running-gear preset.
 */
@Context
public class KuaYueRunningGearCreativeTabs {
    public static final CreativeTabReg CARRIAGE_TAB =
            tab("kuayue_carriage", "itemGroup.kuayue_carriage", "gc220ii_head_1");

    public static final CreativeTabReg FREIGHT_TAB =
            tab("kuayue_freight", "itemGroup.kuayue_freight", "c31_floor");

    public static final CreativeTabReg LOCO_TAB =
            tab("kuayue_loco", "itemGroup.kuayue_loco", "dfh21_head");

    private static CreativeTabReg tab(String id, String titleKey, String iconItemPath) {
        return new CreativeTabReg(id)
                .title(Component.translatable(titleKey))
                .icon(() -> {
                    Item item = BuiltInRegistries.ITEM.get(
                            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, iconItemPath));
                    if (item == null || item == Items.AIR) {
                        item = BuiltInRegistries.ITEM.get(
                                ResourceLocation.withDefaultNamespace("minecart"));
                    }
                    return new ItemStack(item);
                })
                .setParent(KuaYueTrainPanelModule.RUNTIME_REGISTRY_GROUP);
    }
}
