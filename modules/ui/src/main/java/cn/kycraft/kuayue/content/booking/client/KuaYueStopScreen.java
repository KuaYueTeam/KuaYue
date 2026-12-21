package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * The Windows 2000 STOP screen.
 *
 * <p>A bugcheck leaves the user nothing to operate: the video mode is a plain 80-column text screen,
 * the mouse pointer is gone and the keyboard is dead. Windows 2000 then either sits there until the
 * machine is power-cycled or, with the default "Automatically reboot" option, brings itself back up
 * once the screen has been shown and the memory image (if any) has been written. This screen copies
 * that behaviour: it paints the code, the paragraphs and nothing else, swallows every mouse and
 * keyboard event, and restarts the workstation on its own after {@link #REBOOT_TICKS}.</p>
 *
 * <p>The one concession to Minecraft is {@code Esc}, which leaves the workstation instead of leaving
 * the player trapped on a stopped machine. It is deliberately not advertised on the screen, just as
 * the physical power button is not part of the picture.</p>
 */
final class KuaYueStopScreen extends Screen {
    /** Win2000's bugcheck background is VGA blue; the text is plain white. */
    private static final int BLUE = 0xFF000080;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int LEFT = 3;
    private static final int TOP = 4;
    private static final int LINE = 9;
    /** Windows 2000 with "Automatically reboot" restarts by itself shortly after the crash. */
    private static final int REBOOT_TICKS = 160;

    private final String[] rows;
    private final Runnable restart;
    private final Runnable exit;
    private final boolean autoReboot;
    private int ticks;
    private boolean released;
    private float squeeze = -1F;

    KuaYueStopScreen(KuaYueStopCode stop, Runnable restart, Runnable exit, boolean autoReboot) {
        super(Component.literal("STOP: " + stop.number + " " + stop.label));
        this.rows = stop.lines();
        this.restart = restart;
        this.exit = exit;
        this.autoReboot = autoReboot;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public boolean shouldCloseOnEsc() { return false; }

    @Override
    public void init() {
        super.init();
        // A stopped machine has no cursor to show, and hiding it also keeps the pointer away from
        // pixels that are meant to look like a video card output.
        GLFW.glfwSetInputMode(Minecraft.getInstance().getWindow().getWindow(), GLFW.GLFW_CURSOR,
                GLFW.GLFW_CURSOR_HIDDEN);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float tick) {
        // The text screen covers the canvas by itself; nothing of the world may shine through.
        g.fill(0, 0, width, height, TrsSkin.BLACK);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float tick) {
        var viewport = KuaYueDesktop.monitor(width, height);
        viewport.draw(g);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(viewport.x(), viewport.y(), 0);
        pose.scale(viewport.scale(), viewport.scale(), 1);
        TrsSkin.rect(g, 0, 0, KuaYueDesktop.WIDTH, KuaYueDesktop.HEIGHT, BLUE);
        pose.pushPose();
        pose.translate(LEFT, 0, 0);
        pose.scale(fit(), 1, 1);
        for (int row = 0; row < rows.length; row++) {
            TrsSkin.text(g, font, rows[row], 0, TOP + row * LINE, TEXT);
        }
        pose.popPose();
        pose.popPose();
    }

    /** Keep the longest row inside the canvas even if the client font is wider than expected. */
    private float fit() {
        if (squeeze < 0) {
            int widest = 0;
            for (var row : rows) widest = Math.max(widest, font.width(row));
            int available = KuaYueDesktop.WIDTH - LEFT * 2;
            squeeze = widest <= available ? 1F : available / (float) widest;
        }
        return squeeze;
    }

    @Override
    public void tick() {
        if (released) return;
        if (autoReboot && ++ticks >= REBOOT_TICKS) handOver(restart);
    }

    private void handOver(Runnable action) {
        if (released) return;
        released = true;
        action.run();
    }

    @Override
    public void removed() {
        super.removed();
        GLFW.glfwSetInputMode(Minecraft.getInstance().getWindow().getWindow(), GLFW.GLFW_CURSOR,
                GLFW.GLFW_CURSOR_NORMAL);
    }

    // A stopped kernel consumes input and does nothing with it.

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) { return true; }

    @Override public boolean mouseReleased(double mouseX, double mouseY, int button) { return true; }

    @Override public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return true;
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            handOver(exit);
            return true;
        }
        return true;
    }

    @Override public boolean keyReleased(int key, int scan, int modifiers) { return true; }

    @Override public boolean charTyped(char character, int modifiers) { return true; }
}
