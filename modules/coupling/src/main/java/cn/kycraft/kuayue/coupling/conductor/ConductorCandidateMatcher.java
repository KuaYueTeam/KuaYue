package cn.kycraft.kuayue.coupling.conductor;

import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

@FunctionalInterface
public interface ConductorCandidateMatcher {
    @Nullable
    ConductorProvider match(BlockState state);
}
