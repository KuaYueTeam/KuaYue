package cn.kycraft.kuayue.mixins;

import cn.kycraft.kuayue.spi.coupling.ScheduleTracker;
import cn.kycraft.kuayue.spi.coupling.TrainCouplingHook;
import cn.kycraft.kuayue.spi.coupling.TrainDisassembleHook;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.TrackGraph;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.UUID;

@Mixin(Train.class)
public abstract class TrainMixin implements ScheduleTracker {

    @Unique
    private int kuayue$scheduleOwnerIndex = -1;

    @Unique
    private Train kuayue$lastCollidingTrain;

    @Shadow
    public abstract Pair<Train, Vec3> findCollidingTrain(
            Level level,
            Vec3 start,
            Vec3 end,
            ResourceKey<Level> dimension
    );

    @Redirect(
            method = "collideWithOtherTrains",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/simibubi/create/content/trains/entity/Train;findCollidingTrain(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/resources/ResourceKey;)Lnet/createmod/catnip/data/Pair;"
            ),
            remap = false
    )
    private Pair<Train, Vec3> kuayue$captureCollidingTrain(
            Train instance,
            Level level,
            Vec3 start,
            Vec3 end,
            ResourceKey<Level> dimension
    ) {
        Pair<Train, Vec3> pair = instance.findCollidingTrain(level, start, end, dimension);
        this.kuayue$lastCollidingTrain = pair != null ? pair.getFirst() : null;
        return pair;
    }

    @Inject(
            method = "collideWithOtherTrains",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/simibubi/create/content/trains/entity/Train;crash()V"
            ),
            remap = false,
            cancellable = true
    )
    private void kuayue$onCrash(Level level, Carriage carriage, CallbackInfo ci) {
        Train other = this.kuayue$lastCollidingTrain;
        this.kuayue$lastCollidingTrain = null;
        if (other == null) {
            return;
        }
        if (TrainCouplingHook.get().onTrainCollision(carriage.train, other)) {
            ci.cancel();
        }
    }

    @Inject(method = "disassemble", at = @At("HEAD"), cancellable = true, remap = false)
    private void kuayue$beforeDisassemble(
            Direction assemblyDirection,
            BlockPos pos,
            CallbackInfoReturnable<Boolean> cir) {
        var train = (Train) (Object) this;
        String reason = TrainDisassembleHook.beforeDisassemble(train);
        if (reason.isEmpty()) return;
        cir.setReturnValue(false);
        var message = net.minecraft.network.chat.Component.literal("拆车取消，设备写回失败 " + reason);
        var notified = new java.util.HashSet<java.util.UUID>();
        for (var carriage : train.carriages)
            carriage.forEachPresentEntity(entity -> {
                for (var player : entity.level().players())
                    if ((player.distanceToSqr(entity) < 64 * 64 || player.blockPosition().closerThan(pos, 32))
                            && notified.add(player.getUUID())) player.displayClientMessage(message, false);
            });
    }

    @Inject(method = "disassemble", at = @At("RETURN"), remap = false)
    private void kuayue$afterDisassemble(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) TrainCouplingHook.get().onDisassembled((Train) (Object) this);
    }

    @Inject(method = "write", at = @At("RETURN"), remap = false)
    private void kuayue$afterWrite(
            DimensionPalette dimensions,
            HolderLookup.Provider registries,
            CallbackInfoReturnable<CompoundTag> cir
    ) {
        CompoundTag tag = cir.getReturnValue();
        if (tag != null) {
            TrainCouplingHook.get().onTrainWrite((Train) (Object) this, tag, registries);
        }
    }

    @Inject(method = "read", at = @At("RETURN"), remap = false)
    private static void kuayue$afterRead(
            CompoundTag tag,
            HolderLookup.Provider registries,
            Map<UUID, TrackGraph> trackNetworks,
            DimensionPalette dimensions,
            CallbackInfoReturnable<Train> cir
    ) {
        Train train = cir.getReturnValue();
        if (train != null) {
            TrainCouplingHook.get().onTrainRead(train, tag, registries);
        }
    }

    @Override
    public void kuayue$setScheduleOwnerIndex(int index) {
        this.kuayue$scheduleOwnerIndex = index;
    }

    @Override
    public int kuayue$getScheduleOwnerIndex() {
        return this.kuayue$scheduleOwnerIndex;
    }
}
