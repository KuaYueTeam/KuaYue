package cn.kycraft.kuayue.interlocking.survey;

import com.simibubi.create.AllItems;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;

public final class BoundarySign extends Block {
    public BoundarySign(Properties properties) {
        super(properties.noOcclusion().strength(1.5f).pushReaction(PushReaction.BLOCK));
        registerDefaultState(
                defaultBlockState()
                        .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(BlockStateProperties.HORIZONTAL_FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState()
                .setValue(
                        BlockStateProperties.HORIZONTAL_FACING,
                        ctx.getHorizontalDirection().getOpposite());
    }

    private static final VoxelShape POST = box(7, 0, 7, 9, 16, 9);
    private static final VoxelShape EW = Shapes.or(POST, box(6, 7, 1, 10, 16, 15));
    private static final VoxelShape NS = Shapes.or(POST, box(1, 7, 6, 15, 16, 10));

    @Override
    protected VoxelShape getShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return state.getValue(BlockStateProperties.HORIZONTAL_FACING).getAxis() == Direction.Axis.X
                ? EW
                : NS;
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
        if (AllItems.WRENCH.isIn(stack) && hand == InteractionHand.MAIN_HAND) {
            if (player instanceof ServerPlayer p) BoundaryEditor.open(p, pos, false);
            return ItemInteractionResult.SUCCESS;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        if (player instanceof ServerPlayer p) BoundaryEditor.open(p, pos, true);
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void onRemove(
            BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (level instanceof ServerLevel server && !next.is(this)) {
            var links = BoundaryLinks.get(server);
            for (var link : links.index.targets(pos)) links.remove(pos, link.bindingId());
            links.pending = true;
            BoundaryEditor.removed(server, pos);
        }
        super.onRemove(state, level, pos, next, moving);
    }
}
