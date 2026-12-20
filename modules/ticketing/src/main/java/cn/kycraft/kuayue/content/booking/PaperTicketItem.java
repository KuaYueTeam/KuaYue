package cn.kycraft.kuayue.content.booking;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;

import java.util.List;

final class PaperTicketItem extends Item {
    PaperTicketItem(Properties properties) { super(properties); }

    static ItemStack printed(CompoundTag ticket) {
        var stack = new ItemStack(TicketPrinting.TICKET.get());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(ticket));
        return stack;
    }

    static CompoundTag data(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (level.isClientSide) Client.inspect(data(stack));
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        var ticket = data(stack);
        if (ticket.contains("number")) {
            lines.add(Component.literal(ticket.getString("from") + " → " + ticket.getString("destination")));
            lines.add(Component.literal(ticket.getString("train") + "  " + ticket.getString("departure")));
        } else lines.add(Component.literal("空白车票"));
    }

    private static final class Client {
        static void inspect(CompoundTag ticket) {
            var minecraft = net.minecraft.client.Minecraft.getInstance();
            minecraft.setScreen(new PaperTicketScreen(ticket));
        }
    }
}
