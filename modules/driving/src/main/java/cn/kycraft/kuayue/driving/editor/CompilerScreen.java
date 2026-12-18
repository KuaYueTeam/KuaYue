package cn.kycraft.kuayue.driving.editor;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import org.lwjgl.glfw.GLFW;

/** Client-only reference workspace; reopening retains its in-memory draft for this session. */
public final class CompilerScreen extends ModularUIScreen {
    final CompilerLayout layout;
    private boolean released;

    private CompilerScreen(CompilerLayout layout) {
        super(ModularUI.of(layout.build()), Component.literal("LKJ基础数据编制软件2000 "));
        this.layout = layout;
        modularUI.setTickWhileRending(false);
    }

    public static void open() {
        Minecraft.getInstance().setScreen(new CompilerScreen(new CompilerLayout()));
    }

    @Override
    public void tick() {
        super.tick();
        if (!released) modularUI.tick();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (!layout.dismissDialog()) onClose();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    public void refresh() {
        layout.refresh();
    }

    @Override
    public void onClose() {
        LkjWorkspaceClient.action(
                cn.kycraft.kuayue.driving.data.LkjWorkspacePackets.Operation.CLOSE, null);
        modularUI.clearFocus();
        Minecraft.getInstance().setScreen(null);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float tick) {
        g.fill(0, 0, width, height, 0xff303030);
    }

    @Override
    public void removed() {
        if (!released) {
            released = true;
            try {
                modularUI.clearFocus();
                modularUI.onRemoved();
            } finally {
                modularUI.setScreen(null);
            }
        }
        super.removed();
    }
}
