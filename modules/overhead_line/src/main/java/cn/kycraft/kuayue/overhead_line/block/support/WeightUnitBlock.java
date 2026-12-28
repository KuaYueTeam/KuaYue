package cn.kycraft.kuayue.overhead_line.block.support;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Bounds of the rotated 3.5-pixel base and its raised cap. */
public final class WeightUnitBlock extends Block {
    private static final double RADIUS = 1.75 * Math.sqrt(2);
    private static final VoxelShape SHAPE = box(8 - RADIUS, 0, 8 - RADIUS, 8 + RADIUS, 1.2, 8 + RADIUS);
    public WeightUnitBlock(Properties properties) {
        super(properties.noOcclusion());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }
}
