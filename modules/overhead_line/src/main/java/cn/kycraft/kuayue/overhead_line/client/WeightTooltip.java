package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.support.EndWeight;
import cn.kycraft.kuayue.overhead_line.block.support.Tension;
import cn.kycraft.kuayue.overhead_line.block.support.WeightUnitBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.text.DecimalFormat;
import java.util.List;

@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class WeightTooltip {
    private static final String KEY = "tooltip.kuayue.counterweight.";

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void details(ItemTooltipEvent event) {
        if (!(event.getItemStack().getItem() instanceof BlockItem item)
                || !(item.getBlock() instanceof WeightUnitBlock) || !Screen.hasShiftDown()) return;
        boolean steel = BuiltInRegistries.ITEM.getKey(item).getPath().equals("weight_unit_steel");
        var config = EndWeight.displayed;
        var lines = event.getToolTip();
        var fmt = new DecimalFormat("0.##");
        double mass = steel ? config.iron() : config.stone();
        lines.add(Component.empty());
        lines.add(Component.translatable(KEY + "unit", fmt.format(mass),
                fmt.format(mass * Tension.G * config.ratio())).withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable(KEY + "size", fmt.format(config.diameter() * 1000),
                fmt.format(config.thickness() * 1000)).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable(KEY + "rod", config.capacity(), fmt.format(config.ratio()),
                fmt.format(config.rod() + config.tray())).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable(KEY + "full", fmt.format(config.mass(steel, config.capacity())),
                fmt.format(config.ideal(steel, config.capacity()))).withStyle(ChatFormatting.GRAY));
        recommendation(lines, config, config.contact(), steel, "contact");
        recommendation(lines, config, config.messenger(), steel, "messenger");
    }

    private static void recommendation(List<Component> lines, Tension.Equipment config, Tension.Wire wire,
                                       boolean steel, String name) {
        int count = config.recommend(wire, steel);
        var result = count < 0
                ? Component.translatable(KEY + "none").withStyle(ChatFormatting.YELLOW)
                : Component.translatable(KEY + "count", count, Math.round(config.ideal(steel, count)))
                        .withStyle(ChatFormatting.AQUA);
        lines.add(Component.translatable(KEY + name, Math.round(wire.target()), result)
                .withStyle(ChatFormatting.GRAY));
    }
}
