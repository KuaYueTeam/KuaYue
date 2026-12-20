package cn.kycraft.kuayue.signal.mixins.client;

import cn.kycraft.kuayue.interlocking.signal.turnout.TurnoutCurve;

import com.simibubi.create.content.trains.track.BezierConnection;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The ordinary renderer and TrackVisual read the same baked rail poses. */
@Mixin(value = BezierConnection.class, remap = false)
public abstract class TurnoutCurveMixin implements TurnoutCurve {
    @Unique private volatile BezierConnection.SegmentAngles kuayue$visible;

    @Override
    public void kuayue$setVisibleRails(BezierConnection.SegmentAngles angles) {
        kuayue$visible = angles;
    }

    @Inject(method = "getBakedSegments", at = @At("HEAD"), cancellable = true)
    private void kuayue$visibleRails(CallbackInfoReturnable<BezierConnection.SegmentAngles> cir) {
        var current = kuayue$visible;
        if (current != null) cir.setReturnValue(current);
    }
}
