package cn.kycraft.kuayue.content.tech_tree.preview;

import cn.kycraft.kuayue.content.tech_tree.screen.WarThunderTheme;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import cn.kycraft.lattice.rendering.models.mc.backend.GuiModelPreview;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.GuiRenderScope;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSources;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Renders a bundled 3D vehicle blueprint (.nbt schematic) into a cached 2D vehicle image
 * via Lattice's {@link GuiModelPreview}.
 *
 * <p>NBT decoding runs off the render thread, and once rendered into its offscreen framebuffer
 * the resulting {@link FrameTexture} is blitted directly as a static 2D quad so hovering costs
 * virtually nothing per frame.</p>
 */
public final class Blueprint2DPreview {

    /** Compact stat-card vehicle image dimensions in board GUI pixels. */
    public static final int BOX_W = 76;
    public static final int BOX_H = 32;

    /** War Thunder-style 3/4 side angle; zoom scales with actual vehicle length for unified proportions. */
    private static final float PREVIEW_YAW = -0.65f;
    private static final float PREVIEW_PITCH = 0.22f;
    private static final float BASE_ZOOM = 1.75f;
    private static final double REFERENCE_LENGTH = 20.0;

    private static final Map<ResourceLocation, GuiModelPreview> CACHE = new HashMap<>();
    private static final Map<ResourceLocation, List<StructureTemplate.StructureBlockInfo>> DECODED = new ConcurrentHashMap<>();
    private static final Set<ResourceLocation> LOADING = ConcurrentHashMap.newKeySet();
    private static final Set<ResourceLocation> MISSING = ConcurrentHashMap.newKeySet();

    private Blueprint2DPreview() {
    }

    public static boolean hasPreview(@Nullable ResourceLocation file) {
        if (file == null || MISSING.contains(file)) return false;
        GuiModelPreview existing = CACHE.get(file);
        if (existing != null && !existing.isClosed()) return true;
        if (DECODED.containsKey(file)) return true;
        kickOffAsyncDecode(file);
        return false;
    }

    /**
     * Composites the cached 2D vehicle image inside {@code (x, y, boxW, boxH)}.
     */
    public static void render(GuiGraphics graphics, ResourceLocation file, int x, int y, int boxW, int boxH, float partialTick) {
        GuiModelPreview preview = getOrCreateOnRenderThread(file);
        if (preview == null) return;

        // Blueprint-blue framed backdrop behind the rendered vehicle image.
        graphics.fill(x, y, x + boxW, y + boxH, 0xFF16243A);
        graphics.renderOutline(x, y, boxW, boxH, WarThunderTheme.BORDER_BRIGHT);

        int pad = 1;
        int drawX = x + pad;
        int drawY = y + pad;
        int drawW = Math.max(1, boxW - pad * 2);
        int drawH = Math.max(1, boxH - pad * 2);

        FrameTexture cachedFrame = preview.currentFrame();
        if (cachedFrame != null && cachedFrame.textureId() > 0) {
            blitCachedFrame(graphics, cachedFrame.textureId(), drawX, drawY, drawW, drawH);
        } else {
            preview.render(graphics, drawX, drawY, drawW, drawH, partialTick);
        }
    }

    private static void blitCachedFrame(GuiGraphics graphics, int textureId, float x, float y, int width, int height) {
        graphics.flush();
        try (var scope = new GuiRenderScope()) {
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, textureId);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            RenderSystem.enableBlend();
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            RenderSystem.disableCull();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            var pose = graphics.pose().last().pose();
            buffer.addVertex(pose, x, y, 0).setUv(0, 1).setColor(1f, 1f, 1f, 1f);
            buffer.addVertex(pose, x, y + height, 0).setUv(0, 0).setColor(1f, 1f, 1f, 1f);
            buffer.addVertex(pose, x + width, y + height, 0).setUv(1, 0).setColor(1f, 1f, 1f, 1f);
            buffer.addVertex(pose, x + width, y, 0).setUv(1, 1).setColor(1f, 1f, 1f, 1f);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        }
    }

    public static void clear() {
        for (GuiModelPreview preview : CACHE.values()) {
            if (preview != null && !preview.isClosed()) {
                preview.close();
            }
        }
        CACHE.clear();
        DECODED.clear();
        LOADING.clear();
        MISSING.clear();
    }

    private static void kickOffAsyncDecode(ResourceLocation file) {
        if (!LOADING.add(file)) return;
        CompletableFuture.supplyAsync(() -> BlueprintPreview.decodeBlocks(file), Util.backgroundExecutor())
                .whenComplete((blocks, error) -> {
                    LOADING.remove(file);
                    if (error != null || blocks == null || blocks.isEmpty()) {
                        MISSING.add(file);
                    } else {
                        DECODED.put(file, blocks);
                    }
                });
    }

    @Nullable
    private static GuiModelPreview getOrCreateOnRenderThread(ResourceLocation file) {
        if (MISSING.contains(file)) return null;
        GuiModelPreview existing = CACHE.get(file);
        if (existing != null && !existing.isClosed()) return existing;

        List<StructureTemplate.StructureBlockInfo> blocks = DECODED.remove(file);
        if (blocks == null) {
            kickOffAsyncDecode(file);
            return null;
        }
        var level = Minecraft.getInstance().level;
        if (level == null || blocks.isEmpty()) {
            MISSING.add(file);
            return null;
        }
        var source = MinecraftModelSources.blocks(level, blocks);
        double longest = source.dimensions().map(d -> (double) d.longestAxis()).orElse(REFERENCE_LENGTH);
        float unifiedZoom = Math.max(0.65f, Math.min(2.2f, (float) (BASE_ZOOM * (longest / REFERENCE_LENGTH))));
        GuiModelPreview preview = new GuiModelPreview(source);
        preview.setView(PREVIEW_YAW, PREVIEW_PITCH, unifiedZoom);
        CACHE.put(file, preview);
        return preview;
    }
}
