package cn.kycraft.kuayue.parts.interior;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties.ExternalHinge;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import static cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties.EXTERNAL_HINGE;

final class LuggageRackBlock extends HorizontalDirectionalBlock {
    private static final MapCodec<LuggageRackBlock> CODEC = simpleCodec(LuggageRackBlock::new);

    @Override
    protected MapCodec<LuggageRackBlock> codec() { return CODEC; }

    private static final VoxelShape SOUTH = box(0, 0, 2, 16, 15, 16);
    private static final VoxelShape NORTH = box(0, 0, 0, 16, 15, 14);
    private static final VoxelShape EAST = box(2, 0, 0, 16, 15, 16);
    private static final VoxelShape WEST = box(0, 0, 0, 14, 15, 16);

    LuggageRackBlock(Properties properties) {
        super(properties.noOcclusion().strength(1.5f, 3f));
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.SOUTH)
                .setValue(EXTERNAL_HINGE, ExternalHinge.SINGLE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, EXTERNAL_HINGE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection());
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        if (mirror == Mirror.NONE) return state;
        ExternalHinge hinge = switch (state.getValue(EXTERNAL_HINGE)) {
            case LEFT -> ExternalHinge.RIGHT;
            case RIGHT -> ExternalHinge.LEFT;
            default -> state.getValue(EXTERNAL_HINGE);
        };
        return super.mirror(state, mirror).setValue(EXTERNAL_HINGE, hinge);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case NORTH -> NORTH;
            case EAST -> EAST;
            case WEST -> WEST;
            default -> SOUTH;
        };
    }
}
