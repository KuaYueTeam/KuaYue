package cn.kycraft.kuayue.driving.mixins;

import cn.kycraft.kuayue.driving.*;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.simibubi.create.content.contraptions.*;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.*;

/** Keep Create's seat indices/packets; only expand our double seat into two indices. */
@Mixin(value = Contraption.class, remap = false)
public abstract class DriverSeatContraptionMixin {
    @Shadow
    protected abstract BlockPos toLocalPos(BlockPos pos);

    @Unique private final Map<Integer, Entity> kuayue$drivers = new HashMap<>();

    @Inject(method = "moveSeat", at = @At("HEAD"), cancellable = true)
    private void kuayue$captureDrivers(Level world, BlockPos pos, CallbackInfo ci) {
        if (!(world.getBlockState(pos).getBlock() instanceof DriverSeatBlock)) return;
        var c = (Contraption) (Object) this;
        int first = c.getSeats().size();
        var local = toLocalPos(pos);
        c.getSeats().add(local);
        c.getSeats().add(local);
        for (var seat : world.getEntitiesOfClass(DriverSeatEntity.class, new AABB(pos))) {
            if (seat.isVehicle())
                kuayue$drivers.put(first + seat.index(), seat.getFirstPassenger());
        }
        ci.cancel();
    }

    @Inject(method = "onEntityInitialize", at = @At("RETURN"))
    private void kuayue$mountDrivers(
            Level world, AbstractContraptionEntity entity, CallbackInfo ci) {
        if (!world.isClientSide)
            kuayue$drivers.forEach(
                    (index, passenger) -> entity.addSittingPassenger(passenger, index));
        kuayue$drivers.clear();
    }

    @WrapOperation(
            method = "addPassengersToWorld",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/simibubi/create/content/contraptions/actors/seat/SeatBlock;isSeatOccupied(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean kuayue$checkDoubleSeat(Level world, BlockPos pos, Operation<Boolean> original) {
        return !(world.getBlockState(pos).getBlock() instanceof DriverSeatBlock)
                && original.call(world, pos);
    }

    @WrapOperation(
            method = "addPassengersToWorld",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/simibubi/create/content/contraptions/actors/seat/SeatBlock;sitDown(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)V"))
    private void kuayue$restoreDriver(
            Level world, BlockPos pos, Entity passenger, Operation<Void> original) {
        if (!(world.getBlockState(pos).getBlock() instanceof DriverSeatBlock)) {
            original.call(world, pos, passenger);
            return;
        }
        var c = (Contraption) (Object) this;
        Integer index = c.getSeatMapping().get(passenger.getUUID());
        if (index != null && index >= 0 && index < c.getSeats().size())
            DriverSeatBlock.sit(
                    world, pos, passenger, index - c.getSeats().indexOf(c.getSeats().get(index)));
    }
}
