package cn.kycraft.kuayue.driving;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/** An installed instrument owns its actions and presentation payload. */
public interface InstrumentRuntime extends DeviceRuntime {
    long epoch();

    /** Relative navigation can continue while an earlier cursor update is in flight. */
    default boolean acceptsEpoch(String action, long received) { return received == epoch(); }

    String interactionContext();

    void action(ServerPlayer player, String action, int value);

    /** Reject redundant actions before changing the device or writing its item state. */
    default boolean acceptsAction(String action, int value) { return true; }

    CompoundTag snapshot(ServerPlayer player);

    default void observe(ServerPlayer player) {}

    default void releaseObserver(ServerPlayer player) {}

    /** Release only a menu's transmission cache. A read-only view never owns a session. */
    default void releaseReadOnly(ServerPlayer player) {}
}
