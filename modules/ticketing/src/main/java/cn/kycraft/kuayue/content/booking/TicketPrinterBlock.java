package cn.kycraft.kuayue.content.booking;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.shapes.Shapes;

final class TicketPrinterBlock extends HorizontalDirectionalBlock {
    private static final VoxelShape[] SHAPES = new VoxelShape[4];
    static {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            SHAPES[facing.get2DDataValue()] = Shapes.or(
                    rotated(facing, 2, 0, 0, 14, 2, 6),
                    rotated(facing, 2, 0, 6, 14, 10, 16),
                    rotated(facing, 2, 7, 0, 14, 10, 6),
                    rotated(facing, 9, 2, 0, 14, 7, 6),
                    rotated(facing, 2, 2, 0, 3, 7, 6),
                    rotated(facing, 3, 5, 1, 9, 7, 6));
        }
    }

    private static VoxelShape rotated(Direction facing, double x1, double y1, double z1,
                                      double x2, double y2, double z2) {
        return switch (facing) {
            case EAST -> box(16 - z2, y1, x1, 16 - z1, y2, x2);
            case SOUTH -> box(16 - x2, y1, 16 - z2, 16 - x1, y2, 16 - z1);
            case WEST -> box(z1, y1, 16 - x2, z2, y2, 16 - x1);
            default -> box(x1, y1, z1, x2, y2, z2);
        };
    }

    TicketPrinterBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return simpleCodec(TicketPrinterBlock::new);
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(FACING).get2DDataValue()];
    }
}
