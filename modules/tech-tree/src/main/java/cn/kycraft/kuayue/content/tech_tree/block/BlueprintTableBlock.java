package cn.kycraft.kuayue.content.tech_tree.block;

import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeTableSurface;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.Map;

/**
 * Blueprint table.
 *
 * <p>Horizontal facing matches the reference blockstate ({@code facing=north/east/south/west}) and the
 * world-space blueprint scene is oriented with it.</p>
 */
public class BlueprintTableBlock extends HorizontalDirectionalBlock implements EntityBlock, TechTreeMenuHost {

    public static final MapCodec<BlueprintTableBlock> CODEC = simpleCodec(BlueprintTableBlock::new);
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    /** Model-fitted voxel shapes per horizontal facing (table base + wide tabletop). */
    private static final Map<Direction, VoxelShape> SHAPES = buildShapes();

    private static Map<Direction, VoxelShape> buildShapes() {
        Map<Direction, VoxelShape> map = new EnumMap<>(Direction.class);
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            VoxelShape base = rotatedBox(-8, 0, 0, 24, 16, 16, dir);
            VoxelShape top = rotatedBox(-11, 16, -2, 27, 18, 18, dir);
            map.put(dir, Shapes.or(base, top));
        }
        return map;
    }

    private static VoxelShape rotatedBox(double x1, double y1, double z1,
                                         double x2, double y2, double z2, Direction facing) {
        return switch (facing) {
            case EAST -> Block.box(16 - z2, y1, x1, 16 - z1, y2, x2);
            case SOUTH -> Block.box(16 - x2, y1, 16 - z2, 16 - x1, y2, 16 - z1);
            case WEST -> Block.box(z1, y1, 16 - x2, z2, y2, 16 - x1);
            default -> Block.box(x1, y1, z1, x2, y2, z2);
        };
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.getOrDefault(state.getValue(FACING), SHAPES.get(Direction.NORTH));
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    public BlueprintTableBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LIT, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        // The board faces the player who places the table, like the reference block.
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    /** Degrees used by the board transform for each facing. */
    /**
     * Board rotation for a facing, in degrees, where SOUTH is the orientation that reads upright.
     *
     * <p>The table cannot be a plain clockwise count from NORTH: the board is anchored on SOUTH, so NORTH is
     * the far side of the cycle. Expressing it against the enum instead of four hard-coded cases keeps the
     * relationship in one place. The world transform uses negative yaw for each clockwise step.</p>
     *
     * <p>Consumers: {@code BlueprintTableBlockEntity.yaw()} feeds this straight into a {@code rotateY}, and
     * {@code TechTreeTableSurface.tableTransform} applies this yaw directly.</p>
     */
    public static float yawOf(Direction facing) {
        // Rotate from the reference facing toward the requested one, one quarter turn at a time.
        Direction cursor = REFERENCE_FACING;
        for (int quarter = 0; quarter < 4; quarter++) {
            if (cursor == facing) return -quarter * 90f;
            cursor = cursor.getClockWise();
        }
        return 0f;
    }

    /** The facing whose board orientation reads upright to the player; the yaw cycle starts here. */
    public static final Direction REFERENCE_FACING = Direction.SOUTH;

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BlueprintTableBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (!level.isClientSide || type != BlueprintTableRegistry.BLOCK_ENTITY.getEntry()) return null;
        return BlueprintTableBlock::tickBoard;
    }

    private static void tickBoard(Level level, BlockPos pos, BlockState state, BlockEntity entity) {
        if (entity instanceof BlueprintTableBlockEntity table) {
            TechTreeTableSurface.ensureMounted(table);
            table.tickLamp();
        }
    }

    /** Right click focuses the board on this table. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (player.isShiftKeyDown()) return InteractionResult.PASS;
        if (level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof BlueprintTableBlockEntity table) {
                TechTreeTableSurface.focusTable(table);
            }
            return InteractionResult.SUCCESS;
        }
        // Nothing to do on the server: the snapshot comes back over the RPC the client sends once the
        // surface is mounted, and the tree has no container to open.
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (newState.is(this)) return;
        if (!level.isClientSide) BlueprintTableRegistry.dropSlots(pos);
        if (level.isClientSide) {
            TechTreeTableSurface.pruneNow(pos.immutable());
        }
    }
}
