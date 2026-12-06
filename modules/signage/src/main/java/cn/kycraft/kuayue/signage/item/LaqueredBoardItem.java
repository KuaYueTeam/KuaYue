package cn.kycraft.kuayue.signage.item;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * Data-driven laquered board item (水牌). Right-clicking a bottom train panel attaches
 * and opens the laquered board editor.
 */
public class LaqueredBoardItem extends Item {

    public LaqueredBoardItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltips, TooltipFlag flag) {
        tooltips.add(Component.translatable("item.kuayue.laquered_board_tooltip"));
        super.appendHoverText(stack, context, tooltips, flag);
    }
}
