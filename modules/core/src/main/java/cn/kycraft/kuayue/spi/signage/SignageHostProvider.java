package cn.kycraft.kuayue.spi.signage;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;

/**
 * Host blocks implement this to resolve a {@link SignageHost} at a world position.
 */
public interface SignageHostProvider {

    Optional<SignageHost> resolve(Level level, BlockPos pos, BlockState state);
}
