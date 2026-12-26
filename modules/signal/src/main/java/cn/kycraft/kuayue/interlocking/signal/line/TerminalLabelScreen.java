package cn.kycraft.kuayue.interlocking.signal.line;

import cn.kycraft.kuayue.interlocking.survey.SurveyRails.Terminal;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class TerminalLabelScreen extends Screen {
    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        TerminalLabels.receive.bind(v -> Minecraft.getInstance().setScreen(new TerminalLabelScreen(v)));
    }

    private final TerminalLabels.View view;
    private EditBox name;

    private TerminalLabelScreen(TerminalLabels.View view) {
        super(Component.literal("端子排 · 方向名称"));
        this.view = view;
    }

    @Override protected void init() {
        int x = width / 2 - 120, y = height / 2;
        String text = name == null ? view.name() : name.getValue();
        name = new EditBox(font, x, y - 15, 240, 20, Component.literal("方向名称"));
        name.setMaxLength(Terminal.NAME_LIMIT);
        name.setValue(text);
        addRenderableWidget(name);
        setInitialFocus(name);
        addRenderableWidget(Button.builder(Component.literal("保存"), b -> save()).bounds(x, y + 28, 76, 20).build());
        addRenderableWidget(Button.builder(Component.literal("清空"), b -> {
            name.setValue("");
            setFocused(name);
        }).bounds(x + 82, y + 28, 76, 20).build());
        addRenderableWidget(Button.builder(Component.literal("取消"), b -> onClose()).bounds(x + 164, y + 28, 76, 20).build());
    }

    private void save() {
        PacketDistributor.sendToServer(new TerminalLabels.Save(view.token(), name.getValue()));
        onClose();
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (name.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            save();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int x = width / 2, y = height / 2;
        g.fill(x - 132, y - 62, x + 132, y + 60, 0xf020252b);
        g.drawCenteredString(font, title, x, y - 50, 0xffffff);
        g.drawCenteredString(font, font.plainSubstrByWidth(view.location(), 244), x, y - 33, 0xdde6f0);
        g.drawCenteredString(font, "仅作本端标注，可留空。重新测绘后更新图纸。", x, y + 12, 0xffcc66);
    }
}
