package cn.kycraft.kuayue.content.creative_tab.client;

import cn.kycraft.lattice.create.client.model.CreateModelSources;
import cn.kycraft.lattice.rendering.models.mc.backend.GuiModelPreview;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.GuiRenderScope;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab.Page;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Static blueprint previews shown inside the catalog's model buttons.
 *
 * <p>Each page with a blueprint gets a Lattice {@link GuiModelPreview} built from its primary
 * schematic with the same default camera as the creative tab's main blueprint preview, its
 * initial zoom fitted to the schematic's rendered block bounds. The
 * preview is rendered once into its offscreen framebuffer and on following frames the cached
 * {@link FrameTexture} is blitted as a static quad inside the requested rectangle; no orbit,
 * pan or zoom input is attached to these thumbnails.</p>
 */
final class CatalogBlueprintThumbnails {

    private static final Logger LOGGER = LoggerFactory.getLogger(CatalogBlueprintThumbnails.class);

    /** Matches the default camera of the main blueprint preview. */
    private static final float PREVIEW_YAW = -.55f;
    private static final float PREVIEW_PITCH = .25f;

    private static final int MAX_CACHED_THUMBNAILS = 16;
    private static final int MAX_FAILED_PAGES = 256;

    private final Map<Page, Thumbnail> thumbnails = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Page, Thumbnail> eldest) {
            if (size() > MAX_CACHED_THUMBNAILS) {
                release(eldest.getValue());
                return true;
            }
            return false;
        }
    };
    private final Set<Page> failed = new LinkedHashSet<>();
    @Nullable
    private Level boundLevel;

    /**
     * Draws the static blueprint preview of {@code page} inside {@code (x, y, size, size)}.
     * Returns {@code false} when the page has no usable blueprint or its preview failed, so
     * the caller can fall back to showing the page name.
     */
    boolean render(
            GuiGraphics graphics,
            Page page,
            int x,
            int y,
            int size,
            float partialTick
    ) {
        Level level = Minecraft.getInstance().level;
        if (level == null) {
            return false;
        }
        if (level != boundLevel) {
            boundLevel = level;
            releaseAll();
        }
        if (failed.contains(page)) {
            return false;
        }
        Thumbnail thumbnail = thumbnails.get(page);
        if (thumbnail != null && (thumbnail.preview.isClosed() || thumbnail.level != level)) {
            release(thumbnail);
            thumbnails.remove(page);
            thumbnail = null;
        }
        if (thumbnail == null) {
            thumbnail = create(page, level);
            if (thumbnail == null) {
                return false;
            }
            thumbnails.put(page, thumbnail);
        }
        GuiModelPreview preview = thumbnail.preview;
        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        FrameTexture frame = preview.currentFrame();
        if (!thumbnail.rendered
                || frame == null
                || frame.textureId() <= 0
                || thumbnail.guiScale != guiScale) {
            if (!preview.render(graphics, x, y, size, size, partialTick)) {
                LOGGER.warn(
                        "Unable to render catalog blueprint preview for {}/{}: {}",
                        page.getPackId(),
                        page.getParcelId(),
                        preview.failure()
                );
                markFailed(page);
                release(thumbnail);
                thumbnails.remove(page);
                return false;
            }
            thumbnail.rendered = true;
            thumbnail.guiScale = guiScale;
            return true;
        }
        blitCachedFrame(graphics, frame.textureId(), x, y, size, size);
        return true;
    }

    /** Releases every preview and its offscreen framebuffer. */
    void dispose() {
        releaseAll();
        boundLevel = null;
    }

    private void releaseAll() {
        for (Thumbnail thumbnail : thumbnails.values()) {
            release(thumbnail);
        }
        thumbnails.clear();
        failed.clear();
    }

    private void markFailed(Page page) {
        if (failed.size() >= MAX_FAILED_PAGES && !failed.contains(page)) {
            var iterator = failed.iterator();
            if (iterator.hasNext()) {
                iterator.next();
                iterator.remove();
            }
        }
        failed.add(page);
    }

    @Nullable
    private Thumbnail create(Page page, Level level) {
        StructureTemplate template = page.getPrimarySchematic().orElse(null);
        if (template == null) {
            markFailed(page);
            return null;
        }
        try {
            MinecraftModelSource source = CreateModelSources.schematic(level, template);
            GuiModelPreview created = null;
            try {
                float zoom = BlueprintPreviewFraming.fitZoom(source, 1.0f, PREVIEW_YAW, PREVIEW_PITCH);
                created = new GuiModelPreview(source);
                created.setView(PREVIEW_YAW, PREVIEW_PITCH, zoom);
                return new Thumbnail(created, level);
            } catch (RuntimeException failure) {
                if (created != null) {
                    try {
                        created.close();
                    } catch (RuntimeException ignored) {
                        // Keep the construction failure as the reported cause.
                    }
                } else {
                    try {
                        source.close();
                    } catch (RuntimeException ignored) {
                        // Keep the construction failure as the reported cause.
                    }
                }
                throw failure;
            }
        } catch (RuntimeException failure) {
            LOGGER.warn(
                    "Unable to build catalog blueprint preview for {}/{}",
                    page.getPackId(),
                    page.getParcelId(),
                    failure
            );
            markFailed(page);
            return null;
        }
    }

    private static void release(Thumbnail thumbnail) {
        try {
            if (!thumbnail.preview.isClosed()) {
                thumbnail.preview.close();
            }
        } catch (RuntimeException failure) {
            LOGGER.warn("Unable to close catalog blueprint preview", failure);
        }
    }

    private static void blitCachedFrame(
            GuiGraphics graphics,
            int textureId,
            float x,
            float y,
            int width,
            int height
    ) {
        graphics.flush();
        try (GuiRenderScope ignored = new GuiRenderScope()) {
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, textureId);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            RenderSystem.enableBlend();
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            RenderSystem.blendFuncSeparate(
                    GL11.GL_ONE,
                    GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE,
                    GL11.GL_ONE_MINUS_SRC_ALPHA
            );
            RenderSystem.disableCull();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            var buffer = Tesselator.getInstance().begin(
                    VertexFormat.Mode.QUADS,
                    DefaultVertexFormat.POSITION_TEX_COLOR
            );
            var pose = graphics.pose().last().pose();
            buffer.addVertex(pose, x, y, 0).setUv(0, 1).setColor(1f, 1f, 1f, 1f);
            buffer.addVertex(pose, x, y + height, 0).setUv(0, 0).setColor(1f, 1f, 1f, 1f);
            buffer.addVertex(pose, x + width, y + height, 0).setUv(1, 0).setColor(1f, 1f, 1f, 1f);
            buffer.addVertex(pose, x + width, y, 0).setUv(1, 1).setColor(1f, 1f, 1f, 1f);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        }
    }

    private static final class Thumbnail {

        private final GuiModelPreview preview;
        private final Level level;
        private boolean rendered;
        private double guiScale;

        private Thumbnail(GuiModelPreview preview, Level level) {
            this.preview = preview;
            this.level = level;
        }
    }
}
