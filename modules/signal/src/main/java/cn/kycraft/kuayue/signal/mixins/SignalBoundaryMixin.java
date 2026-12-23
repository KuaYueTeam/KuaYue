package cn.kycraft.kuayue.signal.mixins;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignalBlock;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackInsulatorBlock;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.trains.signal.SignalBlockEntity;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 让合并进同一个 {@link SignalBoundary} 的非 Create 原版信号方块实体在需要时同时登记到两侧。
 *
 * <p>不以 {@code Blocks.AIR} 作为判断条件，避免 Create 原版 {@link SignalBlockEntity} 在拆除瞬间
 * 方块状态先变空气时触发重复登记。</p>
 */
@Mixin(value = SignalBoundary.class, remap = false)
public abstract class SignalBoundaryMixin {

    @WrapMethod(method = "blockEntityAdded")
    private void kuayue$onBlockEntityAdded(BlockEntity blockEntity, boolean front, Operation<Void> original) {
        Block block = blockEntity.getBlockState().getBlock();
        if (blockEntity instanceof SignalBlockEntity
                || !(block instanceof TrackInsulatorBlock || block instanceof ConfiguredSignalBlock<?>)) {
            original.call(blockEntity, front);
            return;
        }
        original.call(blockEntity, true);
        original.call(blockEntity, false);
    }
}
