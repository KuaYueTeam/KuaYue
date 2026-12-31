package cn.kycraft.kuayue.content.tech_tree.preview;

import cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab.Page;
import cn.kycraft.kuayue.content.creative_tab.client.BlueprintPreviewFraming;
import cn.kycraft.kuayue.content.tech_tree.TechTreeSystem;
import cn.kycraft.lattice.create.client.model.CreateModelSources;
import cn.kycraft.lattice.rendering.models.mc.backend.GuiModelPreview;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.GuiRenderScope;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.output.FrameTexture;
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

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Flattened 3D blueprint thumbnails for the blueprint table home page footer. Each parcel page with
 * a blueprint gets a lazily built, LRU-cached Lattice {@link GuiModelPreview} rendered into an
 * offscreen framebuffer and blitted from its {@link FrameTexture}.
 */
public final class HomeBlueprintPreviews {

    /** Matches the default camera of the creative tab blueprint previews. */
    private static final float PREVIEW_YAW = -.55f;
    private static final float PREVIEW_PITCH = .25f;

    /** Footer tiles cached at once; the row shows only a handful, the rest are evicted lazily. */
    private static final int MAX_CACHED_TILES = 16;
    private static final int MAX_FAILED_PAGES = 128;

    private final Map<Page, Thumbnail> tiles = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Page, Thumbnail> eldest) {
            if (size() > MAX_CACHED_TILES) {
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
     * Draws the flattened blueprint thumbnail of one parcel page into the given GUI rectangle.
     *
     * @param graphics     GUI graphics to draw into
     * @param page         creative-tab page whose primary schematic is previewed
     * @param x            left edge in GUI pixels
     * @param y            top edge in GUI pixels
     * @param width        destination width in GUI pixels
     * @param height       destination height in GUI pixels
     * @param partialTick  partial render tick forwarded to the preview
     * @return {@code true} when a preview was drawn; {@code false} when the page has no drawable model
     */
    public boolean renderTile(GuiGraphics graphics, Page page, int x, int y, int width, int height,
                              float partialTick) {
        Level level = prepare(page);
        if (level == null) return false;
        Thumbnail thumbnail = tiles.get(page);
        if (thumbnail != null && (thumbnail.preview.isClosed() || thumbnail.level != level)) {
            release(thumbnail);
            tiles.remove(page);
            thumbnail = null;
        }
        if (thumbnail == null) {
            thumbnail = create(page, level, width, height);
            if (thumbnail == null) return false;
            tiles.put(page, thumbnail);
        }
        try {
            if (draw(graphics, thumbnail, page, x, y, width, height, partialTick)) return true;
        } catch (RuntimeException failure) {
            TechTreeSystem.logWarn("Unable to draw blueprint home preview for "
                    + page.getPackId() + "/" + page.getParcelId(), failure);
            markFailed(page);
        }
        release(thumbnail);
        tiles.remove(page);
        return false;
    }

    /** Releases every cached preview and resets failure/level state. Call on the render thread. */
    public void dispose() {
        releaseAll();
        boundLevel = null;
    }

    /** Drops stale previews on a level change and returns the client level when {@code page} is drawable. */
    @Nullable
    private Level prepare(Page page) {
        Level level = Minecraft.getInstance().level;
        if (level == null) return null;
        if (level != boundLevel) {
            boundLevel = level;
            releaseAll();
        }
        return failed.contains(page) ? null : level;
    }

    private void releaseAll() {
        for (Thumbnail thumbnail : tiles.values()) {
            release(thumbnail);
        }
        tiles.clear();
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
    private Thumbnail create(Page page, Level level, int width, int height) {
        StructureTemplate template = page.getPrimarySchematic().orElse(null);
        if (template == null) {
            markFailed(page);
            return null;
        }
        try {
            MinecraftModelSource source = CreateModelSources.schematic(level, template);
            GuiModelPreview created = null;
            try {
                float aspect = height <= 0 ? 1f : (float) width / height;
                float zoom = BlueprintPreviewFraming.fitZoom(source, aspect, PREVIEW_YAW, PREVIEW_PITCH);
                created = new GuiModelPreview(source);
                created.setView(PREVIEW_YAW, PREVIEW_PITCH, zoom);
                return new Thumbnail(created, level, width, height);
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
            TechTreeSystem.logWarn(
                    "Unable to build blueprint home preview for " + page.getPackId() + "/" + page.getParcelId(),
                    failure
            );
            markFailed(page);
            return null;
        }
    }

    private boolean draw(GuiGraphics graphics, Thumbnail thumbnail, Page page,
                         int x, int y, int width, int height, float partialTick) {
        GuiModelPreview preview = thumbnail.preview;
        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        FrameTexture frame = preview.currentFrame();
        if (!thumbnail.rendered
                || frame == null
                || frame.textureId() <= 0
                || thumbnail.guiScale != guiScale
                || thumbnail.width != width
                || thumbnail.height != height) {
            if (!preview.render(graphics, x, y, width, height, partialTick)) {
                TechTreeSystem.logWarn("Unable to render blueprint home preview for {}/{}: {}",
                        page.getPackId(), page.getParcelId(), preview.failure());
                markFailed(page);
                return false;
            }
            thumbnail.rendered = true;
            thumbnail.guiScale = guiScale;
            thumbnail.width = width;
            thumbnail.height = height;
            return true;
        }
        blitCachedFrame(graphics, frame.textureId(), x, y, width, height);
        return true;
    }

    private static void release(Thumbnail thumbnail) {
        try {
            if (!thumbnail.preview.isClosed()) {
                thumbnail.preview.close();
            }
        } catch (RuntimeException failure) {
            TechTreeSystem.logWarn("Unable to close blueprint home preview", failure);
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
        private int width;
        private int height;
        private boolean rendered;
        private double guiScale;

        private Thumbnail(GuiModelPreview preview, Level level, int width, int height) {
            this.preview = preview;
            this.level = level;
            this.width = width;
            this.height = height;
        }
    }
}
