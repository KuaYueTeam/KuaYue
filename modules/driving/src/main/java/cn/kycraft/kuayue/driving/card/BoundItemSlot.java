package cn.kycraft.kuayue.driving.card;

import cn.kycraft.kuayue.storage.Workstation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import java.util.UUID;

/** A transfer pins one insertion, even if the same physical card returns before the next tick. */
public record BoundItemSlot(Workstation.Reader reader, long revision, UUID cardId) {
    public static BoundItemSlot bind(Workstation.Reader reader) {
        if (reader == null || !reader.connected()) throw new IllegalArgumentException("请连接 IC 卡读写器");
        return new BoundItemSlot(reader, reader.revision(), LkjCardItem.identity(reader.card(), true));
    }

    public ItemStack validate(MinecraftServer server) {
        if (!reader.connected() || revision != reader.revision()
                || !cardId.equals(LkjCardItem.identity(reader.card(), false)))
            throw new IllegalArgumentException("IC 卡已拔出或更换");
        return reader.card();
    }
}
