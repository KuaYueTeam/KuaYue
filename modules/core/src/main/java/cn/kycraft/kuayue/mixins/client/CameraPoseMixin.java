package cn.kycraft.kuayue.mixins.client;

import cn.kycraft.kuayue.client.ClientCameraPose;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class CameraPoseMixin {
    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Shadow
    protected abstract void setRotation(float yaw, float pitch, float roll);

    @Inject(method = "setup", at = @At("TAIL"))
    private void kuayue$applyPose(BlockGetter level, Entity entity, boolean detached,
                                  boolean mirrored, float partialTick, CallbackInfo ci) {
        ClientCameraPose pose = ClientCameraPose.resolve((Camera) (Object) this);
        if (pose == null) return;
        setPosition(pose.position());
        setRotation(pose.yaw(), pose.pitch(), 0f);
    }
}
