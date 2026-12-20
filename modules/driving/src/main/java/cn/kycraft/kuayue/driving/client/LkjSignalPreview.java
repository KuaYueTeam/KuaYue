package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.LkjCabSignal;
import cn.kycraft.kuayue.driving.LkjCurve;
import cn.kycraft.kuayue.driving.LkjDisplayData;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/** Isolated lamp test. No host, seat, or train input is bound to this screen. */
@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class LkjSignalPreview extends ModularUIScreen {
    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        var command = Commands.literal("lkj_signal");
        for (var signal : LkjCabSignal.values()) {
            command.then(
                    Commands.literal(signal.name())
                            .executes(
                                    c -> {
                                        var mc = Minecraft.getInstance();
                                        mc.tell(() -> mc.setScreen(new LkjSignalPreview(signal)));
                                        return 1;
                                    }));
        }
        event.getDispatcher().register(Commands.literal("kuayue").then(command));
    }

    public LkjSignalPreview(LkjCabSignal signal) {
        super(ModularUI.of(screen(signal)), Component.literal("机车信号试灯"));
    }

    private static UI screen(LkjCabSignal signal) {
        var view = LkjDisplayData.View.empty();
        var curve = LkjCurve.View.unavailable(LkjCurve.Status.DISCONNECTED);
        var panel = new UIElement().layout(l -> l.widthPercent(100).heightPercent(100));
        panel.style(
                s ->
                        s.backgroundTexture(
                                (g, mx, my, x, y, w, h, pt) -> {
                                    float scale = Math.min(w / 800f, h / 600f);
                                    g.pose().pushPose();
                                    g.pose()
                                            .translate(
                                                    x + (w - scale * 800) / 2,
                                                    y + (h - scale * 600) / 2,
                                                    0);
                                    g.pose().scale(scale, scale, 1);
                                    LkjDisplay.drawNative(g, view, curve, signal);
                                    g.pose().popPose();
                                }));
        return UI.of(panel);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
