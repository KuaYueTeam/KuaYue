package cn.kycraft.kuayue.driving.card;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/** Captures the real inventory slot once; never searches for a replacement card. */
public record BoundItemSlot(UUID playerId, int slot, UUID cardId) {
    public static BoundItemSlot bind(ServerPlayer player) {
        // @TODO: Replacing with computer block
        int slot = player.getInventory().selected;
        return new BoundItemSlot(
                player.getUUID(),
                slot,
                LkjCardItem.identity(player.getInventory().getItem(slot), true));
    }

    public ItemStack validate(MinecraftServer server) {
        var player = server.getPlayerList().getPlayer(playerId);
        if (player == null || slot < 0 || slot >= player.getInventory().getContainerSize())
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "workspace.kuayue.error.card_holder_offline"));
        var stack = player.getInventory().getItem(slot);
        if (!(stack.getItem() instanceof LkjCardItem))
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "workspace.kuayue.error.card_removed"));
        if (!cardId.equals(LkjCardItem.identity(stack, false)))
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "workspace.kuayue.error.card_replaced"));
        return stack;
    }
}
