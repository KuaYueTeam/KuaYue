package cn.kycraft.kuayue.content.booking.client;

import static cn.kycraft.kuayue.content.booking.ComputerPreview.*;

import cn.kycraft.lattice.rendering.models.mc.backend.ui.GuiRenderScope;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.WorldUiFramebuffer;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.function.Consumer;

/** A small, filtered replica of the application surface. Never reads the game's framebuffer. */
final class MonitorPicture implements AutoCloseable {
    private DynamicTexture texture;
    private byte[] pending;

    void receive(byte[] pixels) {
        if (pixels.length == BYTES) pending = pixels;
    }

    boolean paint(GuiGraphics g, int width, int height) {
        if (pending != null) {
            if (texture == null) texture = new DynamicTexture(WIDTH, HEIGHT, false);
            var image = texture.getPixels();
            for (int i = 0; i < WIDTH * HEIGHT; i++) {
                int rgb = (pending[i * 2] & 255) | (pending[i * 2 + 1] & 255) << 8;
                int r = (rgb >> 11) * 255 / 31, green = (rgb >> 5 & 63) * 255 / 63, b = (rgb & 31) * 255 / 31;
                image.setPixelRGBA(i % WIDTH, i / WIDTH, 0xff000000 | b << 16 | green << 8 | r);
            }
            texture.upload();
            texture.setFilter(true, false);
            pending = null;
        }
        if (texture == null) return false;
        g.flush();
        try (var ignored = new GuiRenderScope()) {
            draw(g, texture.getId(), width, height, 0, 1);
        }
        return true;
    }

    @Override public void close() {
        pending = null;
        if (texture != null) texture.close();
        texture = null;
    }

    private static void draw(GuiGraphics g, int texture, float width, float height, float top, float bottom) {
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, texture);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        var quad = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        var pose = g.pose().last().pose();
        quad.addVertex(pose, 0, 0, 0).setUv(0, top);
        quad.addVertex(pose, 0, height, 0).setUv(0, bottom);
        quad.addVertex(pose, width, height, 0).setUv(1, bottom);
        quad.addVertex(pose, width, 0, 0).setUv(1, top);
        BufferUploader.drawWithShader(quad.buildOrThrow());
    }

    static final class Capture implements AutoCloseable {
        private static final int W = WIDTH * 3, H = HEIGHT * 3;
        private final WorldUiFramebuffer layer = new WorldUiFramebuffer(), reduced = new WorldUiFramebuffer();
        private final ByteBuffer samples = BufferUtils.createByteBuffer(W * H * 4);
        private long sampleAt, resendAt;
        private byte[] previous;

        void present(GuiGraphics g, Runnable paint, Consumer<byte[]> publish) {
            var window = Minecraft.getInstance().getWindow();
            int w = window.getWidth(), h = window.getHeight();
            long now = Util.getMillis();
            if (now < sampleAt || w <= 0 || h <= 0) {
                paint.run();
                return;
            }
            sampleAt = now + 300;
            // Render exactly once, at the operator's full resolution. Flush anything queued by
            // the world or other mods before binding the empty application-only layer.
            g.flush();
            try (var ignored = new GuiRenderScope()) {
                var frame = layer.render(w, h, () -> {
                    paint.run();
                    g.flush();
                });
                float scale = (float) window.getGuiScale();
                draw(g, frame.textureId(), w / scale, h / scale, 1, 0);
                reduced.render(W, H, () -> read(frame));
            }
            var pixels = pack();
            if (now >= resendAt || !Arrays.equals(previous, pixels)) {
                previous = pixels;
                resendAt = now + 2000;
                publish.accept(pixels);
            }
        }

        private void read(FrameTexture frame) {
            float fit = Math.min((float) W / frame.width(), (float) H / frame.height());
            int x = Math.round((W - frame.width() * fit) / 2), y = Math.round((H - frame.height() * fit) / 2);
            int target = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, frame.framebufferId());
            GL30.glBlitFramebuffer(0, 0, frame.width(), frame.height(), x, H - y, W - x, y,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, target);
            GL11.glReadPixels(0, 0, W, H, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, samples);
        }

        // A 3x3 box filter keeps thin rails and lettering from flickering on the miniature.
        private byte[] pack() {
            byte[] pixels = new byte[BYTES];
            int i = 0;
            for (int y = 0; y < H; y += 3) for (int x = 0; x < W; x += 3) {
                int r = 0, g = 0, b = 0;
                for (int row = 0; row < 3; row++) {
                    int start = ((y + row) * W + x) * 4;
                    for (int p = start; p < start + 12; p += 4) {
                        r += samples.get(p) & 255;
                        g += samples.get(p + 1) & 255;
                        b += samples.get(p + 2) & 255;
                    }
                }
                int rgb = r / 72 << 11 | g / 36 << 5 | b / 72;
                pixels[i++] = (byte) rgb;
                pixels[i++] = (byte) (rgb >> 8);
            }
            return pixels;
        }

        @Override public void close() {
            layer.close();
            reduced.close();
        }
    }
}
