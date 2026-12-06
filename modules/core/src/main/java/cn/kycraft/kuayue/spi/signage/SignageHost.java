package cn.kycraft.kuayue.spi.signage;

import net.minecraft.server.level.ServerPlayer;

/**
 * Host abstraction for blocks that store and display signage.
 * Hosts read data and commit confirmed edits through their own storage.
 */
public interface SignageHost {

    HostDescription describe();

    HostSnapshot read();

    CommitResult commit(
            ServerPlayer player,
            HostSnapshot expected,
            SignageDocument replacement
    );
}
