package cn.kycraft.kuayue.signage.item;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * Data-driven colored brush item (带颜色的刷子) used to edit existing laquered boards
 * and carriage signage on train panels.
 */
public class ColoredBrushItem extends Item {

    public ColoredBrushItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltips, TooltipFlag flag) {
        tooltips.add(Component.translatable("item.kuayue.colored_brush.tooltip"));
        super.appendHoverText(stack, context, tooltips, flag);
    }
}
