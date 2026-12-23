package cn.kycraft.kuayue.driving;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/** An installed instrument owns its actions and presentation payload. */
public interface InstrumentRuntime extends DeviceRuntime {
    long epoch();

    String interactionContext();

    void action(ServerPlayer player, String action, int value);

    CompoundTag snapshot(ServerPlayer player);

    default void observe(ServerPlayer player) {}

    default void releaseObserver(ServerPlayer player) {}
}
