package cn.kycraft.kuayue.content.booking.mixin.client;

import cn.kycraft.kuayue.content.booking.client.KuaYueOsRecovery;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;

import java.util.Objects;

/** Leave Minecraft's ordinary crash handling in place for screens outside the workstation. */
@Mixin(Screen.class)
public abstract class WorkstationScreenFailureMixin {
    @WrapMethod(method = "wrapScreenError")
    private static void kuayue$guardScreenCallback(Runnable action, String phase, String screenName,
                                                   Operation<Void> original) {
        var screen = Minecraft.getInstance().screen;
        try {
            original.call(action, phase, screenName);
        } catch (RuntimeException error) {
            if (screen == null || !Objects.equals(screen.getClass().getCanonicalName(), screenName)
                    || !KuaYueOsRecovery.handleScreenFailure(screen, phase, error)) throw error;
        }
    }

    @WrapMethod(method = "init(Lnet/minecraft/client/Minecraft;II)V")
    private void kuayue$guardScreenInit(Minecraft minecraft, int width, int height, Operation<Void> original) {
        try {
            original.call(minecraft, width, height);
        } catch (RuntimeException error) {
            if (!KuaYueOsRecovery.handleScreenFailure((Screen) (Object) this, "Opening a window", error)) throw error;
        }
    }

    @WrapMethod(method = "renderWithTooltip")
    private void kuayue$guardScreenRender(GuiGraphics graphics, int x, int y, float partialTick, Operation<Void> original) {
        var pose = graphics.pose();
        var originalPose = pose.last();
        try {
            original.call(graphics, x, y, partialTick);
        } catch (RuntimeException error) {
            if (!KuaYueOsRecovery.handleScreenFailure((Screen) (Object) this, "Drawing a window", error)) throw error;
            while (pose.last() != originalPose && !pose.clear()) pose.popPose();
            RenderSystem.disableScissor();
        }
    }
}
