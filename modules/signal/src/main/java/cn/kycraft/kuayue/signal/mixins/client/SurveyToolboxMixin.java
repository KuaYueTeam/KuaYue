package cn.kycraft.kuayue.signal.mixins.client;

import cn.kycraft.kuayue.interlocking.survey.SurveyClient;
import com.simibubi.create.content.equipment.toolbox.ToolboxHandlerClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ToolboxHandlerClient.class, remap = false)
public abstract class SurveyToolboxMixin {
    @Inject(method = "onKeyInput", at = @At("HEAD"), cancellable = true)
    private static void kuayue$surveyTool(int key, boolean pressed, CallbackInfo ci) {
        if (SurveyClient.ownsToolboxKey(key)) ci.cancel();
    }
}
