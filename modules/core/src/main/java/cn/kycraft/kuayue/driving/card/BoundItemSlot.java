package cn.kycraft.kuayue.driving.card;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/** Captures the real inventory slot once; never searches for a replacement card. */
public record BoundItemSlot(UUID playerId, int slot, UUID cardId) {
    public static BoundItemSlot bind(ServerPlayer player) {
        //@TODO: Replacing with computer block
        int slot = player.getInventory().selected;
        return new BoundItemSlot(
                player.getUUID(),
                slot,
                LkjCardItem.identity(player.getInventory().getItem(slot), true));
    }

    public ItemStack validate(MinecraftServer server) {
        var player = server.getPlayerList().getPlayer(playerId);
        if (player == null || slot < 0 || slot >= player.getInventory().getContainerSize())
            throw new IllegalStateException("卡片持有人或槽位已离线");
        var stack = player.getInventory().getItem(slot);
        if (!(stack.getItem() instanceof LkjCardItem))
            throw new IllegalStateException("原槽位卡片已被替换或移走");
        if (!cardId.equals(LkjCardItem.identity(stack, false)))
            throw new IllegalStateException("原槽位卡片已被替换");
        return stack;
    }
}
