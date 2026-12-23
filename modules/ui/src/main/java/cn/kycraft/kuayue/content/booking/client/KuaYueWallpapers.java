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
    private static final List<String> BUILTIN_NAMES = List.of("机车列阵", "机务段", "桥上列车", "东风机车",
            "夕阳客列", "红色列车", "桐枫客技所", "集装箱列车", "列阵俯瞰", "站场晨光");
    private static final Entry SOLID = solid("", "纯蓝桌面", TrsSkin.DESKTOP);
    static final List<Entry> SOLID_COLORS = List.of(
            SOLID,
            solid("solid:teal", "青绿", 0xFF008080),
            solid("solid:navy", "深蓝", 0xFF223A62),
            solid("solid:charcoal", "炭黑", 0xFF25282C),
            solid("solid:gray", "灰色", 0xFF737982),
            solid("solid:silver", "银灰", 0xFFC0C0C0),
            solid("solid:ivory", "米白", 0xFFDCD3BE),
            solid("solid:sand", "沙褐", 0xFF897263),
            solid("solid:green", "墨绿", 0xFF365649),
            solid("solid:olive", "橄榄绿", 0xFF66704D),
            solid("solid:wine", "酒红", 0xFF663E4B),
            solid("solid:purple", "灰紫", 0xFF585172));
    static final KuaYueWallpapers INSTANCE = new KuaYueWallpapers();

    record Entry(String id, String name, int builtin, Path file, Integer color) {
        boolean solid() { return color != null; }
    }
    record Picture(ResourceLocation texture, int width, int height) {}

    private Entry selected = SOLID;
    private Picture picture;
    private boolean initialized;
    private boolean previewLoaded;

    private static Entry solid(String id, String name, int color) {
        return new Entry(id, name, 0, null, color);
    }

    Path directory() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config/kuayueos2000/wallpapers");
    }

    private Path preference() {
        return directory().resolveSibling("wallpaper.txt");
    }

    static List<Entry> builtins() {
        var entries = new ArrayList<Entry>(BUILTIN_NAMES.size());
        for (int i = 1; i <= BUILTIN_NAMES.size(); i++) {
            entries.add(new Entry("builtin:" + i, BUILTIN_NAMES.get(i - 1), i, null, null));
        }
        return entries;
    }

    List<Entry> entries() throws IOException {
        var entries = builtins();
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
                        entries.add(new Entry("custom:" + name, name, 0, path, null));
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
            setBuiltin(entry);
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
            for (Entry entry : SOLID_COLORS) {
                if (entry.id().equals(id)) {
                    selected = entry;
                    return;
                }
            }
            var candidates = id.startsWith("custom:") ? entries() : builtins();
            for (Entry entry : candidates) {
                if (!entry.id().equals(id)) continue;
                if (entry.file() == null) setBuiltin(entry);
                else try (NativeImage image = readCustom(entry.file(), 1920)) { picture = upload(image, CUSTOM_TEXTURE); }
                selected = entry;
                break;
            }
        } catch (IOException ignored) {
            // An unavailable wallpaper falls back to the plain desktop.
        }
    }

    private void setBuiltin(Entry entry) {
        if (picture != null && CUSTOM_TEXTURE.equals(picture.texture())) {
            Minecraft.getInstance().getTextureManager().release(CUSTOM_TEXTURE);
        }
        picture = builtinPicture(entry);
    }

    private static Picture builtinPicture(Entry entry) {
        int index = entry.builtin();
        return index == 0 ? null : new Picture(ResourceLocation.fromNamespaceAndPath(
                "kuayue", "textures/gui/booking/wallpapers/" + index + ".png"),
                index == 2 ? 1280 : index == 4 ? 1850 : 1728, index == 2 ? 800 : 1080);
    }

    Picture preview(Entry entry) throws IOException {
        if (entry.file() == null) {
            releasePreview();
            return builtinPicture(entry);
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
        paint(graphics, selected, picture, x, y, width, height);
    }

    static void paint(GuiGraphics graphics, Entry entry, Picture picture, int x, int y, int width, int height) {
        TrsSkin.rect(graphics, x, y, width, height, entry.solid() ? entry.color() : TrsSkin.DESKTOP);
        if (picture == null || width <= 0 || height <= 0) return;
        int cropWidth = Math.max(1, Math.min(picture.width(), picture.height() * width / height));
        int cropHeight = Math.max(1, Math.min(picture.height(), picture.width() * height / width));
        graphics.blit(picture.texture(), x, y, width, height,
                (picture.width() - cropWidth) / 2f, (picture.height() - cropHeight) / 2f,
                cropWidth, cropHeight, picture.width(), picture.height());
    }
}
