package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.lattice.rendering.models.mc.backend.ui.GuiRenderScope;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.ModelPreviewCamera;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.PreviewRenderBuffers;
import cn.kycraft.lattice.rendering.models.mc.scene.LayerLayout;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

import java.util.List;

/**
 * Two-pass composite preview for C/C2 double-arm supports.
 *
 * <p>The edited arm is rendered first into color A with its opaque depth written to a shared
 * depth texture D. The other arm is then rendered into a separate color B that is attached to
 * the same depth texture D: fragments behind the opaque arm fail the depth test, fragments in
 * front pass and may update D. Finally B is composited over A with the inactive opacity using
 * premultiplied alpha. This keeps both arms (and their IK goal glue boxes) in one coherent
 * depth order regardless of camera side, and is why a near faded arm correctly covers a far
 * opaque arm while a near opaque arm still occludes a far faded arm.</p>
 */
public final class CompositeSupportPreview implements AutoCloseable {
    /** One arm render pass in composite order: opaque active pass first, faded inactive pass second. */
    public record Layer(int arm, boolean translucent, float opacity) {}

    public static List<Layer> layers(int activeArm, float inactiveOpacity) {
        if (activeArm != 0 && activeArm != 1)
            throw new IllegalArgumentException("Composite preview expects arm 0 or 1: " + activeArm);
        if (!Float.isFinite(inactiveOpacity) || inactiveOpacity <= 0 || inactiveOpacity > 1)
            throw new IllegalArgumentException("Inactive preview opacity must be in (0, 1]");
        return List.of(new Layer(activeArm, false, 1f), new Layer(1 - activeArm, true, inactiveOpacity));
    }

    private final OverheadSupportPreviewSource[] sources;
    private final PreviewRenderBuffers buffers = new PreviewRenderBuffers();
    private float[] view = {-.55f, .25f, 1, 0, 0};
    private int framebufferA, textureA, framebufferB, textureB, depthTexture;
    private int width, height;
    private boolean closed;
    @Nullable private String failure;

    /** Sources are indexed by arm (0 = left, 1 = right). */
    public CompositeSupportPreview(OverheadSupportPreviewSource[] sources) {
        if (sources.length != 2) throw new IllegalArgumentException("Composite preview needs two arm sources");
        this.sources = sources.clone();
        for (int arm = 0; arm < 2; arm++) {
            if (sources[arm].armFilter() != arm)
                throw new IllegalArgumentException("Source " + arm + " must render arm " + arm);
        }
    }

    public void setView(float yaw, float pitch, float zoom, float panX, float panY) {
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch) || !Float.isFinite(zoom) || zoom <= 0
                || !Float.isFinite(panX) || !Float.isFinite(panY))
            throw new IllegalArgumentException("Invalid preview rotation, zoom or pan");
        view = new float[]{yaw, pitch, zoom, panX, panY};
    }

    public boolean isClosed() { return closed; }
    @Nullable public String failure() { return failure; }

    public boolean render(GuiGraphics graphics, float x, float y, int width, int height, float partialTick,
                          int activeArm, float inactiveOpacity) {
        RenderSystem.assertOnRenderThread();
        if (closed || width <= 0 || height <= 0) return false;
        var layers = layers(activeArm, inactiveOpacity);
        graphics.flush();
        try {
            sources[layers.get(0).arm()].setRenderPillars(true);
            sources[layers.get(1).arm()].setRenderPillars(false);
            var frames = new MinecraftModelSource.Snapshot[2];
            for (int i = 0; i < 2; i++) {
                var layer = layers.get(i);
                var snapshot = sources[layer.arm()].snapshot(LayerLayout.ASSEMBLED, partialTick);
                if (snapshot == null) {
                    failure = "Model source is empty or unavailable";
                    return false;
                }
                frames[i] = snapshot;
            }
            var v = view;
            var activeFrame = frames[0];
            var camera = ModelPreviewCamera.frame(activeFrame.bounds().minimum(), activeFrame.bounds().maximum(),
                    (float) width / height, v[0], v[1], v[2], v[3], v[4]);
            double scale = Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
            int pixelsX = Math.toIntExact((long) Math.ceil(width * scale));
            int pixelsY = Math.toIntExact((long) Math.ceil(height * scale));
            ensureSize(pixelsX, pixelsY);
            try (var scope = new GuiRenderScope()) {
                renderArm(framebufferA, pixelsX, pixelsY, frames[0], camera.modelView(),
                        camera.projection(), partialTick, true);
                renderArm(framebufferB, pixelsX, pixelsY, frames[1], camera.modelView(),
                        camera.projection(), partialTick, false);
                compositeSecondOverFirst(framebufferA, pixelsX, pixelsY, textureB, inactiveOpacity);
            }
            drawToGui(graphics, x, y, width, height);
            failure = null;
            return true;
        } catch (RuntimeException error) {
            failure = error.getClass().getSimpleName() + ": " + error.getMessage();
            return false;
        }
    }

    private void renderArm(int framebuffer, int pixelsX, int pixelsY,
                           MinecraftModelSource.Snapshot snapshot, Matrix4f modelView, Matrix4f projection,
                           float partialTick, boolean clearDepth) {
        bindFramebuffer(framebuffer);
        RenderSystem.viewport(0, 0, pixelsX, pixelsY);
        RenderSystem.disableScissor();
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthMask(clearDepth);
        float[] previousClearColor = new float[4];
        double[] previousClearDepth = new double[1];
        GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, previousClearColor);
        GL11.glGetDoublev(GL11.GL_DEPTH_CLEAR_VALUE, previousClearDepth);
        try {
            RenderSystem.clearColor(0, 0, 0, 0);
            RenderSystem.clearDepth(1);
            RenderSystem.clear(clearDepth ? GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT
                    : GL11.GL_COLOR_BUFFER_BIT, false);
        } finally {
            RenderSystem.clearColor(previousClearColor[0], previousClearColor[1], previousClearColor[2],
                    previousClearColor[3]);
            RenderSystem.clearDepth(previousClearDepth[0]);
        }
        buffers.begin(framebuffer, pixelsX, pixelsY);
        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
        var modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushMatrix().identity();
        RenderSystem.applyModelViewMatrix();
        try {
            RenderSystem.disableScissor();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.setShaderFogStart(Float.MAX_VALUE);
            RenderSystem.setShaderFogEnd(Float.MAX_VALUE);
            Minecraft.getInstance().gameRenderer.lightTexture().turnOnLightLayer();
            var pose = new PoseStack();
            pose.mulPose(modelView);
            snapshot.render(new MinecraftModelSource.Context(pose, buffers, projection, partialTick,
                    LightTexture.FULL_BRIGHT));
        } finally {
            try {
                buffers.flush();
            } finally {
                modelViewStack.popMatrix();
                RenderSystem.applyModelViewMatrix();
            }
        }
    }

    /** Composites B over A with premultiplied alpha; B already passed A's depth test and wrote its own. */
    private void compositeSecondOverFirst(int target, int pixelsX, int pixelsY, int sourceTexture, float opacity) {
        bindFramebuffer(target);
        RenderSystem.viewport(0, 0, pixelsX, pixelsY);
        PreviewAlphaShader.bind();
        RenderSystem.setShaderTexture(0, sourceTexture);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.enableBlend();
        RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
        RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableScissor();
        RenderSystem.setProjectionMatrix(new Matrix4f(), VertexSorting.DISTANCE_TO_ORIGIN);
        var modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushMatrix().identity();
        RenderSystem.applyModelViewMatrix();
        try {
            var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            addCompositeQuad(buffer, new Matrix4f(), opacity);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        } finally {
            modelViewStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private void drawToGui(GuiGraphics graphics, float x, float y, int width, int height) {
        try (var scope = new GuiRenderScope()) {
            PreviewAlphaShader.bind();
            RenderSystem.setShaderTexture(0, textureA);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.enableBlend();
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            RenderSystem.disableCull();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            addOverlayQuad(buffer, graphics.pose().last().pose(), x, y, width, height);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        }
    }

    /** Full-screen composite quad in normalized device coordinates, premultiplied by the given opacity. */
    static void addCompositeQuad(VertexConsumer buffer, Matrix4f transform, float opacity) {
        buffer.addVertex(transform, -1, -1, 0).setUv(0, 0).setColor(opacity, opacity, opacity, opacity);
        buffer.addVertex(transform, -1, 1, 0).setUv(0, 1).setColor(opacity, opacity, opacity, opacity);
        buffer.addVertex(transform, 1, 1, 0).setUv(1, 1).setColor(opacity, opacity, opacity, opacity);
        buffer.addVertex(transform, 1, -1, 0).setUv(1, 0).setColor(opacity, opacity, opacity, opacity);
    }

    /** Preview panel quad. Float color arguments keep full white; integer arguments would mean 1/255. */
    static void addOverlayQuad(VertexConsumer buffer, Matrix4f pose, float x, float y, float width, float height) {
        buffer.addVertex(pose, x, y, 0).setUv(0, 1).setColor(1f, 1f, 1f, 1f);
        buffer.addVertex(pose, x, y + height, 0).setUv(0, 0).setColor(1f, 1f, 1f, 1f);
        buffer.addVertex(pose, x + width, y + height, 0).setUv(1, 0).setColor(1f, 1f, 1f, 1f);
        buffer.addVertex(pose, x + width, y, 0).setUv(1, 1).setColor(1f, 1f, 1f, 1f);
    }

    private static void bindFramebuffer(int framebuffer) {
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
    }

    private void ensureSize(int nextWidth, int nextHeight) {
        if (framebufferA != 0 && width == nextWidth && height == nextHeight) return;
        int maximum = Math.min(GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE),
                GL11.glGetInteger(GL30.GL_MAX_RENDERBUFFER_SIZE));
        if (nextWidth <= 0 || nextHeight <= 0 || nextWidth > maximum || nextHeight > maximum)
            throw new IllegalArgumentException("Composite preview canvas exceeds GPU texture limits");
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        try {
            deleteFramebuffers();
            textureA = createColorTexture(nextWidth, nextHeight);
            textureB = createColorTexture(nextWidth, nextHeight);
            depthTexture = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL14.GL_DEPTH_COMPONENT24, nextWidth, nextHeight,
                    0, GL11.GL_DEPTH_COMPONENT, GL11.GL_UNSIGNED_INT, 0L);
            framebufferA = createFramebuffer(textureA, depthTexture);
            framebufferB = createFramebuffer(textureB, depthTexture);
            width = nextWidth;
            height = nextHeight;
        } catch (RuntimeException | Error failure) {
            try { deleteFramebuffers(); } catch (RuntimeException ignored) {}
            throw failure;
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
        }
    }

    private static int createColorTexture(int pixelsX, int pixelsY) {
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, pixelsX, pixelsY,
                0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
        return texture;
    }

    private static int createFramebuffer(int colorTexture, int depthTexture) {
        int framebuffer = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D, colorTexture, 0);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                GL11.GL_TEXTURE_2D, depthTexture, 0);
        if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
            GL30.glDeleteFramebuffers(framebuffer);
            throw new IllegalStateException("Cannot allocate complete composite preview canvas");
        }
        return framebuffer;
    }

    private void deleteFramebuffers() {
        if (framebufferA != 0) { GL30.glDeleteFramebuffers(framebufferA); framebufferA = 0; }
        if (framebufferB != 0) { GL30.glDeleteFramebuffers(framebufferB); framebufferB = 0; }
        if (textureA != 0) { GL11.glDeleteTextures(textureA); textureA = 0; }
        if (textureB != 0) { GL11.glDeleteTextures(textureB); textureB = 0; }
        if (depthTexture != 0) { GL11.glDeleteTextures(depthTexture); depthTexture = 0; }
    }

    @Override
    public void close() {
        RenderSystem.assertOnRenderThread();
        if (closed) return;
        closed = true;
        try {
            deleteFramebuffers();
        } finally {
            try {
                buffers.close();
            } finally {
                for (var source : sources) source.close();
            }
        }
    }
}
