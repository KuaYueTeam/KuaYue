package cn.kycraft.kuayue.interlocking.signal.axle;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class AxleCounterBlock extends Block implements IBE<AxleCounterBlockEntity> {
    private static final VoxelShape SHAPE = box(3, 0, 3, 13, 6, 13);

    public AxleCounterBlock(Properties properties) { super(properties.noOcclusion()); }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public Class<AxleCounterBlockEntity> getBlockEntityClass() { return AxleCounterBlockEntity.class; }

    @Override
    public BlockEntityType<? extends AxleCounterBlockEntity> getBlockEntityType() {
        return SignalModule.AXLE_COUNTER.getBlockEntity().getEntry();
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof AxleCounterBlockEntity be) {
            var counter = be.counter();
            if (counter != null && player.isShiftKeyDown() && level.mayInteract(player, pos)) {
                if (!be.resetCounter()) {
                    player.displayClientMessage(Component.literal("已接端子，请通过计轴柜复零"), true);
                    return InteractionResult.SUCCESS;
                }
                player.displayClientMessage(Component.translatable("kuayue.axle_counter.reset"), true);
            } else {
                player.displayClientMessage(counter == null ? Component.translatable("kuayue.axle_counter.unbound")
                        : Component.translatable("kuayue.axle_counter.totals", counter.forward(), counter.reverse()), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        IBE.onRemove(state, level, pos, next);
    }
}
