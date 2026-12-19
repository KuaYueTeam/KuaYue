package cn.kycraft.kuayue.driving.client.render;

import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.logging.LogUtils;

import cn.kycraft.lattice.rendering.models.mc.backend.ui.GuiRenderScope;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.WorldUiFramebuffer;
import cn.kycraft.lattice.rendering.output.FrameTexture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.slf4j.Logger;

import java.util.*;
import java.util.function.Consumer;

/**
 * Per-panel 2x SSAA. No shared texture, font, window or full-screen rendering state is modified.
 */
@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class LkjPanelSurface implements AutoCloseable {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<LkjPanelSurface> LIVE =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<String, String> DIAGNOSTICS = new LinkedHashMap<>();
    private static long tick;
    private final String label;
    private WorldUiFramebuffer target;
    private ByteBufferBuilder storage;
    private MultiBufferSource.BufferSource buffers;
    private long lastUse;
    private boolean failed, rendering, announced, closeRequested;

    public LkjPanelSurface(String label) {
        this.label = label;
    }

    public static Map<String, String> diagnostics() {
        return Map.copyOf(DIAGNOSTICS);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        tick++;
        // Screen removal and hidden tabs must not keep GPU canvases alive. Allocation is lazy.
        for (var surface : List.copyOf(LIVE)) if (tick - surface.lastUse > 200) surface.close();
    }

    public boolean draw(
            GUIContext parent,
            float x,
            float y,
            float width,
            float height,
            Consumer<GUIContext> painter) {
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        int[] box = new int[4];
        GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, box);
        try {
            return drawFrame(parent, x, y, width, height, painter);
        } finally {
            restoreScissor(scissor, box);
        }
    }

    private static void restoreScissor(boolean enabled, int[] box) {
        // Even a disabled scissor retains a rectangle used by a later enable-only caller.
        RenderSystem.enableScissor(box[0], box[1], box[2], box[3]);
        if (!enabled) RenderSystem.disableScissor();
    }

    private boolean drawFrame(
            GUIContext parent,
            float x,
            float y,
            float width,
            float height,
            Consumer<GUIContext> painter) {
        if (failed || width <= 0 || height <= 0) return false;
        if ("false".equalsIgnoreCase(System.getProperty("kuayue.ui.ssaa"))) {
            diagnose("disabled by kuayue.ui.ssaa=false", null);
            return false;
        }
        if (rendering || !parent.visualLayers.isEmpty()) {
            diagnose("direct rendering: nested or LDLib visual-layer target", null);
            return false;
        }
        var pose = new Matrix4f(parent.graphics.pose().last().pose());
        if (Math.abs(pose.m01()) > .00001f
                || Math.abs(pose.m10()) > .00001f
                || pose.m00() <= 0
                || pose.m11() <= 0) {
            diagnose("direct rendering: unsupported rotated/reflected panel", null);
            return false;
        }
        var origin = pose.transformPosition(new Vector3f(x, y, 0));
        var corner = pose.transformPosition(new Vector3f(x + width, y + height, 0));
        float left = origin.x, top = origin.y;
        float guiWidth = corner.x - left, guiHeight = corner.y - top;
        // Resolve against the actual destination viewport, including an optimizer's offscreen
        // target.
        int[] viewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        var projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        int expectedRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int expectedDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        boolean expectedScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        int[] expectedScissorBox = new int[4];
        GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, expectedScissorBox);
        double scaleX = viewport[2] * Math.abs(projection.m00()) / 2.0;
        double scaleY = viewport[3] * Math.abs(projection.m11()) / 2.0;
        int pixelsWide = (int) Math.ceil(guiWidth * scaleX * 2);
        int pixelsHigh = (int) Math.ceil(guiHeight * scaleY * 2);
        if (pixelsWide <= 0 || pixelsHigh <= 0) return false;
        parent.graphics.flush();
        closeRequested = false;
        rendering = true;
        lastUse = tick;
        FrameTexture frame;
        try (var state = new GuiRenderScope()) {
            if (target == null) {
                target =
                        new WorldUiFramebuffer(
                                (read, draw, savedViewport) -> {
                                    GlStateManager._glBindFramebuffer(
                                            GL30.GL_READ_FRAMEBUFFER, read);
                                    GlStateManager._glBindFramebuffer(
                                            GL30.GL_DRAW_FRAMEBUFFER, draw);
                                    RenderSystem.viewport(
                                            savedViewport[0],
                                            savedViewport[1],
                                            savedViewport[2],
                                            savedViewport[3]);
                                });
                storage = new ByteBufferBuilder(256 * 1024);
                buffers = MultiBufferSource.immediate(storage);
                LIVE.add(this);
            }
            frame =
                    target.render(
                            pixelsWide,
                            pixelsHigh,
                            () -> {
                                int framebuffer =
                                        GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
                                boolean stencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
                                GL11.glDisable(GL11.GL_STENCIL_TEST);
                                RenderSystem.setProjectionMatrix(
                                        new Matrix4f()
                                                .setOrtho(
                                                        left,
                                                        left + guiWidth,
                                                        top + guiHeight,
                                                        top,
                                                        999,
                                                        21001),
                                        VertexSorting.ORTHOGRAPHIC_Z);
                                var modelView = RenderSystem.getModelViewStack();
                                modelView
                                        .pushMatrix()
                                        .translation(0, 0, WorldUiFramebuffer.GUI_VIEW_Z);
                                RenderSystem.applyModelViewMatrix();
                                RenderSystem.setShaderColor(1, 1, 1, 1);
                                RenderSystem.disableScissor();
                                RenderSystem.disableCull();
                                RenderSystem.enableDepthTest();
                                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                                RenderSystem.depthMask(true);
                                RenderSystem.colorMask(true, true, true, true);
                                RenderSystem.enableBlend();
                                RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
                                RenderSystem.defaultBlendFunc();
                                var graphics =
                                        new SurfaceGraphics(
                                                parent.graphics,
                                                buffers,
                                                left,
                                                top,
                                                guiWidth,
                                                guiHeight,
                                                pixelsWide,
                                                pixelsHigh);
                                graphics.pose().mulPose(pose);
                                var context =
                                        GUIContext.of(
                                                parent.modularUI,
                                                graphics,
                                                parent.mouseX,
                                                parent.mouseY,
                                                parent.partialTick);
                                context.scissorStack.addAll(parent.scissorStack);
                                if (expectedScissor) {
                                    // Inherit the actual destination clip, even when installed by a
                                    // different GUI renderer instead of LDLib's own context stack.
                                    double x1 =
                                            (2.0
                                                                    * (expectedScissorBox[0]
                                                                            - viewport[0])
                                                                    / viewport[2]
                                                            - 1
                                                            - projection.m30())
                                                    / projection.m00();
                                    double x2 =
                                            (2.0
                                                                    * (expectedScissorBox[0]
                                                                            + expectedScissorBox[2]
                                                                            - viewport[0])
                                                                    / viewport[2]
                                                            - 1
                                                            - projection.m30())
                                                    / projection.m00();
                                    double y1 =
                                            (2.0
                                                                    * (expectedScissorBox[1]
                                                                            - viewport[1])
                                                                    / viewport[3]
                                                            - 1
                                                            - projection.m31())
                                                    / projection.m11();
                                    double y2 =
                                            (2.0
                                                                    * (expectedScissorBox[1]
                                                                            + expectedScissorBox[3]
                                                                            - viewport[1])
                                                                    / viewport[3]
                                                            - 1
                                                            - projection.m31())
                                                    / projection.m11();
                                    graphics.enableScissor(
                                            (int) Math.floor(Math.min(x1, x2)),
                                            (int) Math.floor(Math.min(y1, y2)),
                                            (int) Math.ceil(Math.max(x1, x2)),
                                            (int) Math.ceil(Math.max(y1, y2)));
                                }
                                try {
                                    painter.accept(context);
                                    context.callPostRendering();
                                    // Minecraft.font and replacement Font engines submit through
                                    // this private source.
                                    graphics.flush();
                                    buffers.endBatch();
                                    if (GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
                                            != framebuffer)
                                        throw new IllegalStateException(
                                                "Panel renderer changed the active framebuffer");
                                } finally {
                                    try {
                                        graphics.flush();
                                        buffers.endBatch();
                                    } finally {
                                        modelView.popMatrix();
                                        RenderSystem.applyModelViewMatrix();
                                        if (stencil) GL11.glEnable(GL11.GL_STENCIL_TEST);
                                        else GL11.glDisable(GL11.GL_STENCIL_TEST);
                                    }
                                }
                            });
        } catch (RuntimeException failure) {
            failed = true;
            diagnose("FAILED; using direct rendering", failure);
            close();
            return false;
        } finally {
            rendering = false;
            if (closeRequested) close();
        }
        if (closeRequested) return true;
        int previousSampler = GL30.glGetIntegeri(GL33.GL_SAMPLER_BINDING, 0);
        try (var state = new GuiRenderScope()) {
            // A host renderer's sampler object may override our texture's LINEAR filter.
            // Use this private texture's filter only for the resolve, then restore the sampler.
            GL33.glBindSampler(0, 0);
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, frame.textureId());
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.enableBlend();
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            RenderSystem.blendFuncSeparate(
                    GL11.GL_ONE,
                    GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE,
                    GL11.GL_ONE_MINUS_SRC_ALPHA);
            RenderSystem.disableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            var vertices =
                    Tesselator.getInstance()
                            .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            vertices.addVertex(pose, x, y, 0).setUv(0, 1).setColor(-1);
            vertices.addVertex(pose, x, y + height, 0).setUv(0, 0).setColor(-1);
            vertices.addVertex(pose, x + width, y + height, 0).setUv(1, 0).setColor(-1);
            vertices.addVertex(pose, x + width, y, 0).setUv(1, 1).setColor(-1);
            BufferUploader.drawWithShader(vertices.buildOrThrow());
        } finally {
            GL33.glBindSampler(0, previousSampler);
            restoreScissor(expectedScissor, expectedScissorBox);
        }
        int[] restoredViewport = new int[4], restoredScissorBox = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, restoredViewport);
        GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, restoredScissorBox);
        if (expectedRead != GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING)
                || expectedDraw != GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
                || !Arrays.equals(viewport, restoredViewport)
                || expectedScissor != GL11.glIsEnabled(GL11.GL_SCISSOR_TEST)
                || !Arrays.equals(expectedScissorBox, restoredScissorBox)
                || !projection.equals(RenderSystem.getProjectionMatrix())) {
            failed = true;
            diagnose("FAILED: target/viewport/projection/scissor restoration verification", null);
            close();
            return true;
        }
        String status =
                "2x SSAA "
                        + pixelsWide
                        + "x"
                        + pixelsHigh
                        + " -> "
                        + Math.round(guiWidth * scaleX)
                        + "x"
                        + Math.round(guiHeight * scaleY)
                        + "; render state restored";
        DIAGNOSTICS.put(label, status);
        if (!announced) {
            LOGGER.info("LKJ panel {}: {}", label, status);
            announced = true;
        }
        return true;
    }

    private void diagnose(String reason, Throwable failure) {
        if (Objects.equals(DIAGNOSTICS.put(label, reason), reason)) return;
        if (failure == null) LOGGER.warn("LKJ panel {}: {}", label, reason);
        else LOGGER.warn("LKJ panel {}: {}", label, reason, failure);
    }

    @Override
    public void close() {
        if (rendering) {
            closeRequested = true;
            return;
        }
        if (target != null) {
            target.close();
            target = null;
        }
        if (storage != null) {
            storage.close();
            storage = null;
            buffers = null;
        }
        LIVE.remove(this);
    }

    /**
     * LDLib 2.2.1 assumes the main window for scissor conversion; this canvas owns its conversion.
     */
    private static final class SurfaceGraphics extends GuiGraphics {
        private final float left, top, width, height;
        private final int pixelWidth, pixelHeight, sourceWidth, sourceHeight;
        private final Deque<ScreenRectangle> scissors = new ArrayDeque<>();

        SurfaceGraphics(
                GuiGraphics source,
                MultiBufferSource.BufferSource buffers,
                float left,
                float top,
                float width,
                float height,
                int pixelWidth,
                int pixelHeight) {
            super(Minecraft.getInstance(), buffers);
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
            this.pixelWidth = pixelWidth;
            this.pixelHeight = pixelHeight;
            sourceWidth = source.guiWidth();
            sourceHeight = source.guiHeight();
        }

        @Override
        public int guiWidth() {
            return sourceWidth;
        }

        @Override
        public int guiHeight() {
            return sourceHeight;
        }

        @Override
        public void enableScissor(int x, int y, int right, int bottom) {
            var rect = new ScreenRectangle(x, y, Math.max(0, right - x), Math.max(0, bottom - y));
            if (!scissors.isEmpty()) {
                rect = rect.intersection(scissors.peek());
                if (rect == null) rect = new ScreenRectangle(0, 0, 0, 0);
            }
            scissors.push(rect);
            applyScissor();
        }

        @Override
        public void disableScissor() {
            if (scissors.isEmpty()) throw new IllegalStateException("Unbalanced panel scissor");
            scissors.pop();
            applyScissor();
        }

        @Override
        public boolean containsPointInScissor(int x, int y) {
            if (scissors.isEmpty()) return true;
            var r = scissors.peek();
            return x >= r.left() && x < r.right() && y >= r.top() && y < r.bottom();
        }

        private void applyScissor() {
            flush();
            if (scissors.isEmpty()) {
                RenderSystem.disableScissor();
                return;
            }
            var r = scissors.peek();
            double sx = pixelWidth / (double) width, sy = pixelHeight / (double) height;
            int x = (int) Math.floor((r.left() - left) * sx);
            int y = (int) Math.floor(pixelHeight - (r.bottom() - top) * sy);
            int right = (int) Math.ceil((r.right() - left) * sx);
            int upper = (int) Math.ceil(pixelHeight - (r.top() - top) * sy);
            RenderSystem.enableScissor(x, y, Math.max(0, right - x), Math.max(0, upper - y));
        }
    }
}
