package cn.kycraft.kuayue.overhead_line.tab;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.lattice.registration.minecraft.creative_tab.CreativeTabReg;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

public class AllCrativeTabs {
    private static final ResourceLocation OVERHEAD_LINE_WIRE = ResourceLocation.fromNamespaceAndPath(
            KuaYue.MODID, "overhead_line_wire");

    public static final CreativeTabReg POWER_GRID = new CreativeTabReg("power_grid")
            .title(Component.translatable("itemGroup.kuayue.power_grid"))
            .icon(() -> new ItemStack(BuiltInRegistries.ITEM.get(OVERHEAD_LINE_WIRE)))
            .setParent(KuaYue.REGISTRY);

    private AllCrativeTabs() {}
    public static void register(){}
}
