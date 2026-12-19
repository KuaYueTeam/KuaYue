package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.content.booking.KynFeed;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL11;

import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.io.IOException;

final class KynPortrait {
    private static final int SIZE = 8;
    private static final LinkedHashMap<ResourceLocation, Illustration> ILLUSTRATIONS = new LinkedHashMap<>();
    private record Illustration(ResourceLocation texture, int width, int height) {}
    private final LinkedHashMap<UUID, CompletableFuture<PlayerSkin>> skins = new LinkedHashMap<>();
    private final LinkedHashMap<ResourceLocation, int[]> portraits = new LinkedHashMap<>();

    void clear() {
        skins.clear();
        portraits.clear();
    }

    void paint(GuiGraphics g, UUID player, int x, int y, int size) {
        if (player == null) return;
        var request = skins.computeIfAbsent(player, KynPortrait::skin);
        if (skins.size() > KynFeed.LIMIT) skins.pollFirstEntry();
        var fallback = DefaultPlayerSkin.get(player);
        var selected = request.getNow(fallback);
        int[] pixels = face(g, selected.texture());
        if (pixels == null && !selected.texture().equals(fallback.texture())) pixels = face(g, fallback.texture());
        TrsSkin.rect(g, x - 1, y - 1, size + 2, size + 2, TrsSkin.BLACK);
        TrsSkin.rect(g, x, y, size, size, TrsSkin.SILVER_DARK);
        if (pixels == null) return;
        int pixel = size / SIZE;
        for (int i = 0; i < pixels.length; i++) {
            TrsSkin.rect(g, x + i % SIZE * pixel, y + i / SIZE * pixel, pixel, pixel, pixels[i]);
        }
    }

    void paintIllustration(GuiGraphics g, ResourceLocation source, int x, int y, int width, int height, float crop) {
        var image = ILLUSTRATIONS.computeIfAbsent(source, KynPortrait::loadIllustration);
        if (image == null) TrsSkin.rect(g, x, y, width, height, TrsSkin.SILVER);
        else {
            int rows = Math.max(1, Math.round(crop * image.height()));
            g.blit(image.texture(), x, y, width, height, 0, (image.height() - rows) / 2f,
                    image.width(), rows, image.width(), image.height());
        }
        TrsSkin.outline(g, x, y, width, height, TrsSkin.BLACK);
    }

    private static Illustration loadIllustration(ResourceLocation source) {
        var minecraft = Minecraft.getInstance();
        try (var stream = minecraft.getResourceManager().open(source); var image = NativeImage.read(stream)) {
            int width = 192, height = Math.max(1, image.getHeight() * width / image.getWidth());
            var result = new NativeImage(width, height, false);
            try {
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        int gray = luma(image.getPixelRGBA(x * image.getWidth() / width, y * image.getHeight() / height));
                        result.setPixelRGBA(x, y, 0xFF000000 | gray * 0x010101);
                    }
                }
                var texture = ResourceLocation.fromNamespaceAndPath("kuayue", "kyn/grayscale/" + source.getPath());
                minecraft.getTextureManager().register(texture, new DynamicTexture(result));
                return new Illustration(texture, width, height);
            } catch (RuntimeException failure) {
                result.close();
                throw failure;
            }
        } catch (IOException | RuntimeException unavailable) {
            return null;
        }
    }

    private static CompletableFuture<PlayerSkin> skin(UUID id) {
        var minecraft = Minecraft.getInstance();
        var connection = minecraft.getConnection();
        var info = connection == null ? null : connection.getPlayerInfo(id);
        if (info != null) {
            return minecraft.getSkinManager().getOrLoad(info.getProfile()).exceptionally(e -> DefaultPlayerSkin.get(id));
        }
        return CompletableFuture.supplyAsync(() -> minecraft.getMinecraftSessionService().fetchProfile(id, true))
                .thenCompose(result -> result == null ? CompletableFuture.completedFuture(DefaultPlayerSkin.get(id))
                        : minecraft.getSkinManager().getOrLoad(result.profile()))
                .exceptionally(e -> DefaultPlayerSkin.get(id));
    }

    private int[] face(GuiGraphics g, ResourceLocation texture) {
        int[] existing = portraits.get(texture);
        if (existing != null) return existing;
        g.flush();
        int previouslyBound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            RenderSystem.bindTexture(Minecraft.getInstance().getTextureManager().getTexture(texture).getId());
            int width = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
            int height = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
            if (width < 64 || width > 512 || width % 64 != 0 || height < width / 2 || height > 512) return null;
            int scale = width / 64;
            try (var image = new NativeImage(width, height, false)) {
                image.downloadTexture(0, false);
                int[] pixels = new int[SIZE * SIZE];
                for (int y = 0; y < SIZE; y++) {
                    for (int x = 0; x < SIZE; x++) {
                        int sampleY = (8 + y) * scale + scale / 2;
                        int base = image.getPixelRGBA((8 + x) * scale + scale / 2, sampleY);
                        int overlay = image.getPixelRGBA((40 + x) * scale + scale / 2, sampleY);
                        pixels[y * SIZE + x] = grayscaleFacePixel(base, overlay);
                    }
                }
                portraits.put(texture, pixels);
                if (portraits.size() > KynFeed.LIMIT) portraits.pollFirstEntry();
                return pixels;
            }
        } catch (RuntimeException unavailable) {
            // A texture can be temporarily unavailable during resource reload.
            return null;
        } finally {
            RenderSystem.bindTexture(previouslyBound);
        }
    }

    static int grayscaleFacePixel(int base, int overlay) {
        int opacity = overlay >>> 24;
        int gray = (luma(base) * (255 - opacity) + luma(overlay) * opacity + 127) / 255;
        return 0xFF000000 | gray * 0x010101;
    }

    private static int luma(int abgr) {
        return (299 * (abgr & 255) + 587 * (abgr >>> 8 & 255) + 114 * (abgr >>> 16 & 255)) / 1000;
    }
}
