package cn.kycraft.kuayue.overhead_line.pantograph.block;

import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographBlockEntity;
import cn.kycraft.kuayue.parts.core.panel.SingleArmPantographBlock;
import net.minecraft.core.BlockPos;
import com.simibubi.create.AllItems;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Entity-backed HXD3D single-arm pantograph block. It keeps the original block-state surface
 * ({@code FACING} and {@code OPEN}) and adds:
 *
 * <ul>
 *     <li>a block entity with the mechanical runtime and incremental sync;</li>
 *     <li>normal right-click toggles the raise command (not a raw {@code OPEN} cycle) while the
 *     configured runtime is active; without a usable config it degrades to the original
 *     {@code OPEN} cycle;</li>
 *     <li>a redstone rising edge toggles the raise command once;</li>
 *     <li>the {@code OPEN} property mirrors the raise command in mechanical mode.</li>
 * </ul>
 */
public class PantographBlock extends SingleArmPantographBlock implements EntityBlock {
    public PantographBlock(Properties properties) {
        super(properties);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        // Rendered by the block entity renderer registered by the client package.
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PantographBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                  BlockEntityType<T> type) {
        if (level.isClientSide) {
            return null;
        }
        return (lvl, pos, st, be) -> {
            if (be instanceof PantographBlockEntity pantograph) {
                pantograph.serverTick();
            }
        };
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!AllItems.WRENCH.isIn(stack)) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hitResult) {
        if (player.isShiftKeyDown() || AllItems.WRENCH.isIn(player.getOffhandItem())) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (level.getBlockEntity(pos) instanceof PantographBlockEntity be && be.isMechanicallyActive()) {
            be.toggleRaise();
        } else {
            // Legacy fallback (missing/invalid config or missing block entity): original behaviour.
            level.setBlock(pos, state.cycle(OPEN), Block.UPDATE_ALL);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock,
                                BlockPos neighborPos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, neighborPos, movedByPiston);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof PantographBlockEntity be) {
            be.onNeighborChanged(level.hasNeighborSignal(pos));
        }
    }

    /**
     * Sets the raise command of a placed pantograph, keeping {@code OPEN}, block entity state and
     * incremental sync consistent.
     */
    public static void setRaised(Level level, BlockPos pos, boolean raised) {
        if (level.getBlockEntity(pos) instanceof PantographBlockEntity be) {
            be.setRaised(raised);
        } else if (level.getBlockState(pos).hasProperty(OPEN)) {
            level.setBlock(pos, level.getBlockState(pos).setValue(OPEN, raised), Block.UPDATE_ALL);
        }
    }
}
