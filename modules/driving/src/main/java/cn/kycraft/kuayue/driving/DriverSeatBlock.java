package cn.kycraft.kuayue.driving;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.minecraft.core.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Two original driver positions; occupancy belongs to passengers, never to shared block NBT. */
public final class DriverSeatBlock extends SeatBlock implements EntityBlock, IWrenchable {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public DriverSeatBlock(Properties properties) {
        super(properties, DyeColor.GRAY);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        super.createBlockStateDefinition(b);
        b.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext c) {
        return super.getStateForPlacement(c)
                .setValue(FACING, c.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState s, Rotation r) {
        return s.setValue(FACING, r.rotate(s.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState s, Mirror m) {
        return s.rotate(m.getRotation(s.getValue(FACING)));
    }

    @Override
    protected RenderShape getRenderShape(BlockState s) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos p, BlockState s) {
        return new DriverSeatBlockEntity(p, s);
    }

    public static Vec3 offset(BlockState state, int index) {
        // Same pair of sitting positions as NeoKuaYue, on the ground and on a carriage.
        double side = index == 0 ? .64 : -.64;
        return switch (state.getValue(FACING)) {
            case NORTH -> new Vec3(side, 0, 0);
            case SOUTH -> new Vec3(-side, 0, 0);
            case EAST -> new Vec3(0, 0, side);
            case WEST -> new Vec3(0, 0, -side);
            default -> Vec3.ZERO;
        };
    }

    @Override
    protected ItemInteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit) {
        if (AllItems.WRENCH.isIn(stack))
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        return useWithoutItem(state, level, pos, player, hit).consumesAction()
                ? ItemInteractionResult.SUCCESS
                : ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player.isShiftKeyDown() || player instanceof FakePlayer || player.isPassenger())
            return InteractionResult.PASS;
        if (!level.isClientSide) {
            var center = Vec3.atCenterOf(pos);
            int first =
                    hit.getLocation().distanceToSqr(center.add(offset(state, 0)))
                                    <= hit.getLocation().distanceToSqr(center.add(offset(state, 1)))
                            ? 0
                            : 1;
            if (!sit(level, pos, player, first)) sit(level, pos, player, 1 - first);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static boolean sit(Level level, BlockPos pos, Entity passenger, int index) {
        if (level.isClientSide
                || index < 0
                || index > 1
                || !(level.getBlockState(pos).getBlock() instanceof DriverSeatBlock)) return false;
        if (level.getEntitiesOfClass(
                                DriverSeatEntity.class,
                                new AABB(pos),
                                s -> s.index() == index && s.isVehicle())
                        .size()
                > 0) return false;
        var seat = new DriverSeatEntity(CabModule.SEAT_RIDER.get(), level);
        seat.setIndex(index);
        seat.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
        if (!level.addFreshEntity(seat)) return false;
        if (!passenger.startRiding(seat, true)) {
            seat.discard();
            return false;
        }
        return true;
    }

    @Override
    public VoxelShape getShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(FACING).getAxis() == Direction.Axis.X
                ? Shapes.or(Block.box(2, 0, -8, 14, 16, 4), Block.box(2, 0, 12, 14, 16, 24))
                : Shapes.or(Block.box(-8, 0, 2, 4, 16, 14), Block.box(12, 0, 2, 24, 16, 14));
    }

    @Override
    public VoxelShape getCollisionShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }

    // The original driver seats are not animal pickup or trampoline blocks.
    @Override
    public void updateEntityAfterFallOn(BlockGetter level, Entity entity) {
        entity.setDeltaMovement(entity.getDeltaMovement().multiply(1, 0, 1));
    }
}
