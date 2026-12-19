package cn.kycraft.kuayue.driving.mixins;

import cn.kycraft.kuayue.driving.*;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;

import net.minecraft.core.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Objects;
import java.util.UUID;

@Mixin(value = AbstractContraptionEntity.class, remap = false)
public abstract class DriverSeatPassengerMixin {
    // Create normally treats a block position as a single seat. Keep its mounting and
    // synchronization, but compare our two occupants by seat index instead of block position.
    @WrapOperation(
            method = "addSittingPassenger",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/simibubi/create/content/contraptions/Contraption;getSeatOf(Ljava/util/UUID;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos kuayue$separateOccupants(
            Contraption c,
            UUID occupant,
            Operation<BlockPos> original,
            Entity passenger,
            int seatIndex) {
        var pos = original.call(c, occupant);
        if (seatIndex >= 0 && seatIndex < c.getSeats().size()) {
            var info = c.getBlocks().get(c.getSeats().get(seatIndex));
            if (info != null
                    && info.state().getBlock() instanceof DriverSeatBlock
                    && !Objects.equals(c.getSeatMapping().get(occupant), seatIndex)) return null;
        }
        return pos;
    }

    @Inject(method = "handlePlayerInteraction", at = @At("HEAD"), cancellable = true)
    private void kuayue$selectDriverSeat(
            Player player,
            BlockPos pos,
            Direction side,
            InteractionHand hand,
            CallbackInfoReturnable<Boolean> cir) {
        var entity = (AbstractContraptionEntity) (Object) this;
        if (entity.getContraption() == null) return;
        var info = entity.getContraption().getBlocks().get(pos);
        if (info != null
                && info.state().getBlock() instanceof DriverSeatBlock
                && !AllItems.WRENCH.isIn(player.getItemInHand(hand)))
            cir.setReturnValue(DriverSeatAccess.interact(player, hand, pos, entity));
    }

    @Inject(method = "getPassengerPosition", at = @At("RETURN"), cancellable = true)
    private void kuayue$offsetDriver(
            Entity passenger, float partial, CallbackInfoReturnable<Vec3> cir) {
        var entity = (AbstractContraptionEntity) (Object) this;
        var c = entity.getContraption();
        if (c == null || cir.getReturnValue() == null) return;
        Integer index = c.getSeatMapping().get(passenger.getUUID());
        if (index == null || index < 0 || index >= c.getSeats().size()) return;
        var pos = c.getSeats().get(index);
        var info = c.getBlocks().get(pos);
        if (info == null || !(info.state().getBlock() instanceof DriverSeatBlock)) return;
        var offset = DriverSeatBlock.offset(info.state(), index - c.getSeats().indexOf(pos));
        var center = Vec3.atCenterOf(pos);
        var delta =
                entity.toGlobalVector(center.add(offset), partial)
                        .subtract(entity.toGlobalVector(center, partial));
        cir.setReturnValue(cir.getReturnValue().add(delta));
    }
}
