package cn.kycraft.kuayue.driving.card;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import org.lwjgl.glfw.GLFW;

/** Original-window reconstruction with a local simulated card, never a real device driver. */
public final class IckglScreen extends ModularUIScreen {
    private static final IckglSession SESSION = new IckglSession(true);
    final IckglLayout layout;
    private boolean released;

    private IckglScreen(IckglLayout layout) {
        super(ModularUI.of(layout.build()), Component.literal("IC卡管理、转储系统 "));
        this.layout = layout;
        modularUI.setTickWhileRending(false);
    }

    public static void open() {
        if (cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient.view != null)
            SESSION.update(cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient.view);
        show(IckglLayout.Page.MAIN);
    }

    public static void refresh(cn.kycraft.kuayue.driving.data.LkjWorkspacePackets.Snapshot view) {
        SESSION.update(view);
    }

    static void show(IckglLayout.Page page) {
        Minecraft.getInstance().setScreen(new IckglScreen(new IckglLayout(SESSION, page)));
    }

    @Override
    public void tick() {
        super.tick();
        if (!released) {
            modularUI.tick();
            layout.tick();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            layout.escape();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void onClose() {
        cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient.action(
                cn.kycraft.kuayue.driving.data.LkjWorkspacePackets.Operation.CLOSE, null);
        layout.cancel();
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
            layout.cancel();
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
