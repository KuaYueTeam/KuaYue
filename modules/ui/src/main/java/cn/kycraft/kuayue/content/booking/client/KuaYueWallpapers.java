package cn.kycraft.kuayue.content.booking.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

final class KuaYueWallpapers {
    private static final ResourceLocation CUSTOM_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("kuayue", "desktop_wallpaper");
    private static final ResourceLocation PREVIEW_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("kuayue", "desktop_wallpaper_preview");
    static final Entry SOLID = new Entry("", "纯蓝桌面", null);
    static final KuaYueWallpapers INSTANCE = new KuaYueWallpapers();

    record Entry(String id, String name, Path file) {}
    record Picture(ResourceLocation texture, int width, int height) {}

    private Entry selected = SOLID;
    private Picture picture;
    private boolean initialized;
    private boolean previewLoaded;

    Path directory() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config/kuayueos2000/wallpapers");
    }

    private Path preference() {
        return directory().resolveSibling("wallpaper.txt");
    }

    List<Entry> entries() throws IOException {
        var entries = new ArrayList<Entry>();
        entries.add(SOLID);
        Files.createDirectories(directory());
        try (var paths = Files.list(directory())) {
            paths.filter(path -> Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> {
                        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg");
                    })
                    .sorted(Comparator.comparing(path -> path.getFileName().toString(), String.CASE_INSENSITIVE_ORDER))
                    .forEach(path -> {
                        String name = path.getFileName().toString();
                        entries.add(new Entry("custom:" + name, name, path));
                    });
        }
        return entries;
    }

    Entry selected() {
        initialize();
        return selected;
    }

    Picture selectedPicture() {
        initialize();
        return picture;
    }

    void apply(Entry entry) throws IOException {
        if (entry.file() != null) {
            try (NativeImage image = readCustom(entry.file(), 1920)) {
                storePreference(entry.id());
                picture = upload(image, CUSTOM_TEXTURE);
            }
        } else {
            storePreference(entry.id());
            if (picture != null) Minecraft.getInstance().getTextureManager().release(CUSTOM_TEXTURE);
            picture = null;
        }
        selected = entry;
    }

    private void storePreference(String id) throws IOException {
        Path preference = preference();
        Files.createDirectories(preference.getParent());
        Path temporary = Files.createTempFile(preference.getParent(), "wallpaper-", ".tmp");
        try {
            Files.writeString(temporary, id);
            try {
                Files.move(temporary, preference, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, preference, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private void initialize() {
        if (initialized) return;
        initialized = true;
        try {
            if (!Files.isRegularFile(preference())) return;
            String id = Files.readString(preference());
            if (!id.startsWith("custom:")) return;
            for (Entry entry : entries()) {
                if (!entry.id().equals(id)) continue;
                try (NativeImage image = readCustom(entry.file(), 1920)) {
                    picture = upload(image, CUSTOM_TEXTURE);
                }
                selected = entry;
                break;
            }
        } catch (IOException ignored) {
            // An unavailable wallpaper falls back to the plain desktop.
        }
    }

    Picture preview(Entry entry) throws IOException {
        if (entry.file() == null) {
            releasePreview();
            return null;
        }
        try (NativeImage image = readCustom(entry.file(), 384)) {
            var result = upload(image, PREVIEW_TEXTURE);
            previewLoaded = true;
            return result;
        }
    }

    void releasePreview() {
        if (!previewLoaded) return;
        Minecraft.getInstance().getTextureManager().release(PREVIEW_TEXTURE);
        previewLoaded = false;
    }

    private static NativeImage readCustom(Path path, int maxSize) throws IOException {
        try (var stream = ImageIO.createImageInputStream(path.toFile())) {
            if (stream == null) throw new IOException("Cannot open image");
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException("Unsupported image");
            var reader = readers.next();
            try {
                reader.setInput(stream);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                int step = Math.max(1, (Math.max(width, height) - 1) / maxSize + 1);
                var options = reader.getDefaultReadParam();
                options.setSourceSubsampling(step, step, 0, 0);
                var source = reader.read(0, options);
                var result = new NativeImage(source.getWidth(), source.getHeight(), false);
                for (int y = 0; y < source.getHeight(); y++) {
                    for (int x = 0; x < source.getWidth(); x++) {
                        int rgb = source.getRGB(x, y);
                        result.setPixelRGBA(x, y, 0xFF000000 | (rgb & 255) << 16
                                | (rgb & 0xFF00) | (rgb >>> 16 & 255));
                    }
                }
                return result;
            } finally {
                reader.dispose();
            }
        }
    }

    private static Picture upload(NativeImage source, ResourceLocation texture) {
        var image = new NativeImage(source.getWidth(), source.getHeight(), false);
        image.copyFrom(source);
        var textures = Minecraft.getInstance().getTextureManager();
        textures.register(texture, new DynamicTexture(image));
        return new Picture(texture, image.getWidth(), image.getHeight());
    }

    void paint(GuiGraphics graphics, int x, int y, int width, int height) {
        initialize();
        paint(graphics, picture, x, y, width, height);
    }

    static void paint(GuiGraphics graphics, Picture picture, int x, int y, int width, int height) {
        TrsSkin.rect(graphics, x, y, width, height, TrsSkin.DESKTOP);
        if (picture == null || width <= 0 || height <= 0) return;
        int cropWidth = Math.max(1, Math.min(picture.width(), picture.height() * width / height));
        int cropHeight = Math.max(1, Math.min(picture.height(), picture.width() * height / width));
        graphics.blit(picture.texture(), x, y, width, height,
                (picture.width() - cropWidth) / 2f, (picture.height() - cropHeight) / 2f,
                cropWidth, cropHeight, picture.width(), picture.height());
    }
}
