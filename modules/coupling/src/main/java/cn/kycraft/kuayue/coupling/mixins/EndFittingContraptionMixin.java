package cn.kycraft.kuayue.coupling.mixins;

import static cn.kycraft.kuayue.coupling.attachment.EndFittingBlock.*;

import cn.kycraft.kuayue.coupling.attachment.*;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.contraptions.*;
import com.simibubi.create.content.trains.entity.CarriageContraption;

import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.*;

@Mixin(value = Contraption.class, remap = false)
public abstract class EndFittingContraptionMixin {
    @Shadow
    protected abstract void addBlock(
            Level level, BlockPos pos, Pair<StructureBlockInfo, BlockEntity> block);

    // Glue may enqueue this gap from either end. It must never bridge the two bodies.
    @Inject(method = "moveBlock", at = @At("HEAD"), cancellable = true)
    private void kuayue$stopAtFittings(
            Level world,
            Direction direction,
            Queue<BlockPos> queue,
            Set<BlockPos> visited,
            CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof CarriageContraption
                && queue.peek() != null
                && world.getBlockState(queue.peek()).getBlock() instanceof EndFittingBlock) {
            visited.add(queue.remove());
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "searchMovedStructure", at = @At("RETURN"))
    private void kuayue$collectOwnedHalves(
            Level level, BlockPos anchor, Direction direction, CallbackInfoReturnable<Boolean> cir)
            throws AssemblyException {
        if (!cir.getReturnValueZ() || !((Object) this instanceof CarriageContraption car)) return;
        var blocks = car.getBlocks();
        var hooks = EnumSet.noneOf(Direction.class);
        for (BlockPos local : List.copyOf(blocks.keySet())) {
            for (Direction face : Direction.Plane.HORIZONTAL) {
                var target = local.relative(face);
                var pos = car.anchor.offset(target);
                if (!level.hasChunkAt(pos)
                        || !(level.getBlockState(pos).getBlock() instanceof EndFittingBlock)
                        || !(level.getBlockEntity(pos) instanceof FittingEntity be)) continue;
                var port = be.port(face);
                if (port == null) continue;
                if (face.getAxis() != car.getAssemblyDirection().getAxis()
                        || blocks.containsKey(target)
                        || port.line().mechanical() && !hooks.add(face))
                    throw new AssemblyException(
                            Component.translatable(
                                    "gui.kuayue.end_fitting.invalid", pos.toShortString()));
                var state =
                        EndFittingBlock.of(port.line()).defaultBlockState()
                                .setValue(LINKED, be.getBlockState().getValue(LINKED))
                                .setValue(FACING, face)
                                .setValue(DUAL, false)
                                .setValue(OPEN, port.exposed())
                                .setValue(OTHER_OPEN, true);
                var tag = be.saveWithFullMetadata(level.registryAccess());
                tag.remove("OtherPort");
                tag.put("Port", port.save());
                addBlock(level, pos, Pair.of(new StructureBlockInfo(pos, state, tag), null));
            }
        }
    }

    @Inject(method = "customBlockRemoval", at = @At("HEAD"), cancellable = true)
    private void kuayue$takeOneSide(
            LevelAccessor level,
            BlockPos pos,
            BlockState state,
            CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof CarriageContraption)
                || !(state.getBlock() instanceof EndFittingBlock)) return;
        if (level.getBlockEntity(pos) instanceof FittingEntity mount)
            mount.take(state.getValue(FACING), true);
        cir.setReturnValue(true);
    }

    @WrapOperation(
            method = "addBlocksToWorld",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/simibubi/create/content/contraptions/Contraption;customBlockPlacement(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean kuayue$restoreOneSide(
            Contraption contraption,
            LevelAccessor level,
            BlockPos pos,
            BlockState state,
            Operation<Boolean> original,
            @Local StructureBlockInfo info) {
        if (!(contraption instanceof CarriageContraption)
                || !(state.getBlock() instanceof EndFittingBlock))
            return original.call(contraption, level, pos, state);
        return FittingPlacement.restore(level, pos, state, info.nbt());
    }
}
