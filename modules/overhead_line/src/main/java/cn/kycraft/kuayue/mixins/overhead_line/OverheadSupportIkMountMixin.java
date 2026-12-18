package cn.kycraft.kuayue.mixins.overhead_line;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The current merger rejects dependencies that EmbeddedIkReader's binder already validates.
 * For these support rigs' FIRST mount there is no union to validate: install the bound rig directly.
 * Keep normal merging for all other models and any support skeleton with an existing rig. */
@Mixin(value = Skeleton.class, remap = false)
public abstract class OverheadSupportIkMountMixin {
    @Inject(method = "addIkRig", at = @At("HEAD"), cancellable = true)
    private void kuayue$mountSupportRig(BoundIkRig rig, CallbackInfo callback) {
        var skeleton = (Skeleton) (Object) this;
        boolean sevenChain = rig != null && rig.chains().size() == 7
                && rig.chain("h_arm2_tube3_conn").isPresent() && rig.chain("h_arm2_i_cantilever2").isPresent()
                && skeleton.getBoneMap().containsKey("goal1") && skeleton.getBoneMap().containsKey("goal3");
        boolean fiveChain = rig != null && rig.chains().size() == 5
                && rig.chain("h_cantilever").isPresent() && rig.chain("h_arm_tube").isPresent()
                && rig.chain("h_arm_cantilever").isPresent()
                && skeleton.getBoneMap().containsKey("goal_arm") && skeleton.getBoneMap().containsKey("goal");
        if (skeleton.getIkRig() == null && (sevenChain || fiveChain)) {
            skeleton.setIkRig(rig);
            callback.cancel();
        }
    }
}
