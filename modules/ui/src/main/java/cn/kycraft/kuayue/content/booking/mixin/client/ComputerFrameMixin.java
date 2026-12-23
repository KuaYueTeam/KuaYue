package cn.kycraft.kuayue.content.booking.mixin.client;

import cn.kycraft.kuayue.content.booking.client.TicketOfficeComputerPanel;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.WorldUiFramebuffer;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.components.Renderable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** The canvas owns both the framebuffer and this borrowed handle. Never retain a handle across canvases. */
@Mixin(targets = "cn.kycraft.lattice.rendering.models.mc.backend.ui.WorldUiCanvas", remap = false)
abstract class ComputerFrameMixin {
    @Unique private FrameTexture kuayue$frame;

    @WrapOperation(method = "renderContent", at = @At(value = "INVOKE", target =
            "Lcn/kycraft/lattice/rendering/models/mc/backend/ui/WorldUiFramebuffer;render(IILjava/lang/Runnable;)Lcn/kycraft/lattice/rendering/output/FrameTexture;"))
    private FrameTexture kuayue$paint(WorldUiFramebuffer buffer, int width, int height, Runnable paint,
            Operation<FrameTexture> original, @Local(argsOnly = true) Renderable content) {
        if (!(content instanceof TicketOfficeComputerPanel panel)) return original.call(buffer, width, height, paint);
        if (kuayue$frame == null || kuayue$frame.width() != width || kuayue$frame.height() != height || panel.interactive())
            kuayue$frame = original.call(buffer, width, height, paint);
        return kuayue$frame;
    }
}
