package cn.kycraft.kuayue.parts.core.panel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

public class SingleArmPantographBlock extends FullShapeDirectionalBlock {
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
    /** True when the pantograph base sits half a block below the anchor on a locomotive roof. */
    public static final BooleanProperty RECESSED = BooleanProperty.create("recessed");
    private static final VoxelShape FOLDED = Block.box(0, 0, 0, 16, 11, 16);
    private static final VoxelShape FOLDED_ON_ROOF = FOLDED.move(0, -0.5, 0);
    private static final VoxelShape RAISED_ON_ROOF = Block.box(0, -8, 0, 16, 16, 16);

    public SingleArmPantographBlock(Properties properties) {
        super(properties);
        // Legacy locomotive schematics mount the base half a block below the anchor.
        registerDefaultState(stateDefinition.any().setValue(OPEN, false).setValue(RECESSED, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(OPEN, RECESSED);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        if (state == null) return null;
        BlockPos below = context.getClickedPos().below();
        Level level = context.getLevel();
        return state.setValue(OPEN, false).setValue(RECESSED, isHalfHeight(level.getBlockState(below), level, below));
    }

    @Override
    public BlockState updateShape(BlockState state, Direction side, BlockState neighbor, LevelAccessor level,
                                  BlockPos pos, BlockPos neighborPos) {
        BlockState updated = super.updateShape(state, side, neighbor, level, pos, neighborPos);
        if (side != Direction.DOWN) return updated;
        return updated.setValue(RECESSED, isHalfHeight(neighbor, level, neighborPos));
    }

    private static boolean isHalfHeight(BlockState support, BlockGetter level, BlockPos pos) {
        return support.getCollisionShape(level, pos).max(Direction.Axis.Y) == 0.5;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        boolean recessed = state.getValue(RECESSED);
        if (state.getValue(OPEN)) return recessed ? RAISED_ON_ROOF : Shapes.block();
        return recessed ? FOLDED_ON_ROOF : FOLDED;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (!level.isClientSide()) {
            level.setBlock(pos, state.cycle(OPEN), 3);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }
}
