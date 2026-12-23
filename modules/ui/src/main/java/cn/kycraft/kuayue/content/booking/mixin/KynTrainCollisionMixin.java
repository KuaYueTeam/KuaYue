package cn.kycraft.kuayue.content.booking.mixin;

import cn.kycraft.kuayue.content.booking.KynServer;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Train.class, remap = false)
abstract class KynTrainCollisionMixin {
    @Inject(method = "collideWithOtherTrains", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/trains/entity/Train;crash()V", ordinal = 0))
    private void kynReportCollision(Level level, Carriage carriage, CallbackInfo ci) {
        if (level instanceof ServerLevel serverLevel) KynServer.collision(serverLevel, (Train) (Object) this);
    }
}
