package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.client.ui.ComputerSkin;
import cn.kycraft.kuayue.content.booking.KuaYueFiles;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;

/** Shared desktop and taskbar drawn underneath application windows. */
final class KuaYueDesktop {
    static final int WIDTH = 480;
    static final int HEIGHT = 360;
    static final int TASKBAR_HEIGHT = 24;

    /** KuaYue desktop artwork: 8 cells per row, 16 and 32 pixel variants. */
    private static final ResourceLocation ICONS_SMALL =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/icons.png");
    private static final ResourceLocation ICONS_LARGE =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/icons32.png");
    private static final java.util.List<String> ICON_KINDS = java.util.List.of(
            "computer", "recycle", "folder", "text", "paint", "web", "control", "run", "logoff",
            "power", "program", "programs", "documents", "recycle_full", "sale", "refund",
            "floppy", "harddisk", "cdrom", "volume", "volume_muted",
            "reservation", "reservation_admin", "data_maintenance", "general_query", "routes", "monitor",
            "flash_report", "electronic_reports", "plans", "ticket_stock", "front_audit", "revenue",
            "emergency", "minefield", "snake");
    private static final int ICON_COLUMNS = 8;
    private static final int ICON_ROWS = (ICON_KINDS.size() + ICON_COLUMNS - 1) / ICON_COLUMNS;
    private record IconOffset(float x, float y) {
        static final IconOffset ZERO = new IconOffset(0, 0);
    }
    private static IconOffset[] smallIconOffsets;
    private static IconOffset[] largeIconOffsets;
    private static final int SHORTCUT_WIDTH = 50;
    private static final int SHORTCUT_HEIGHT = 39;
    private static final int SHORTCUT_ICON = 24;
    private static final int SHORTCUT_ICON_X = (SHORTCUT_WIDTH - SHORTCUT_ICON) / 2;
    private static final int SHORTCUT_ICON_Y = 3;
    private static final int SHORTCUT_LABEL_Y = 29;
    private static final int SHORTCUT_TOP = 8;
    private static final int SHORTCUT_ROWS = (HEIGHT - TASKBAR_HEIGHT - SHORTCUT_TOP) / SHORTCUT_HEIGHT;
    private static final int SHORTCUT_COLUMNS = WIDTH / SHORTCUT_WIDTH;
    static final int SHORTCUT_SLOTS = SHORTCUT_COLUMNS * SHORTCUT_ROWS;

    private KuaYueDesktop() { }

    record Viewport(float scale, float x, float y) {
        float appScale() { return scale * .89f; }
        float maximizedScale() { return scale * (HEIGHT - TASKBAR_HEIGHT) / HEIGHT; }
        float appX() { return x + (WIDTH * scale - WIDTH * appScale()) / 2; }
        float appY() { return y + ((HEIGHT - TASKBAR_HEIGHT) * scale - HEIGHT * appScale()) / 2; }

        float clampAppX(double position, float titleLeft, float titleWidth) {
            float visibleTitle = 64 * appScale();
            return (float) Math.clamp(position,
                    x + visibleTitle - (titleLeft + titleWidth) * appScale(),
                    x + WIDTH * scale - visibleTitle - titleLeft * appScale());
        }

        float clampAppY(double position, float titleTop) {
            float titleOffset = titleTop * appScale();
            return (float) Math.clamp(position, y - titleOffset,
                    y + (HEIGHT - TASKBAR_HEIGHT) * scale - titleOffset - 16 * appScale());
        }

        boolean insideWorkArea(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + WIDTH * scale
                    && mouseY >= y && mouseY < y + (HEIGHT - TASKBAR_HEIGHT) * scale;
        }

        void clipWorkArea(GuiGraphics graphics) {
            graphics.enableScissor((int) x, (int) y, Math.round(x + WIDTH * scale),
                    Math.round(y + (HEIGHT - TASKBAR_HEIGHT) * scale));
        }

        boolean handleTaskbar(KuaYueOsSession session, double mouseX, double mouseY) {
            double localX = (mouseX - x) / scale;
            double localY = (mouseY - y) / scale;
            return KuaYueTaskbar.click(session, localX, localY - (HEIGHT - TASKBAR_HEIGHT), session::showStartMenu);
        }
    }

    /** Keeps the restored position while a window fills the desktop work area. */
    static final class WindowBounds {
        private Viewport viewport;
        // Fixed point coordinates in the 480 x 360 desktop, independent of the GUI scale.
        private int x64, y64;
        private boolean positioned;
        private boolean maximized;
        private int windowWidth;

        void layout(Viewport viewport, float offsetX, float offsetY) {
            layout(viewport, offsetX, offsetY, WIDTH, HEIGHT);
        }

        void layout(Viewport viewport, float offsetX, float offsetY, int windowWidth, int windowHeight) {
            this.viewport = viewport;
            this.windowWidth = windowWidth;
            if (!positioned) remember(
                    viewport.appX() + (WIDTH - windowWidth) * viewport.appScale() / 2 + offsetX * viewport.scale(),
                    viewport.appY() + (HEIGHT - windowHeight) * viewport.appScale() / 2 + offsetY * viewport.scale());
        }

        void remember(float x, float y) {
            x64 = Math.round((x - viewport.x()) * 64 / viewport.scale());
            y64 = Math.round((y - viewport.y()) * 64 / viewport.scale());
            positioned = true;
        }

        void capture(net.minecraft.nbt.CompoundTag tag) {
            if (positioned) {
                tag.putInt("X", x64);
                tag.putInt("Y", y64);
            }
            tag.putBoolean("Max", maximized);
        }

        void follow(net.minecraft.nbt.CompoundTag tag) {
            if (tag.contains("X") && tag.contains("Y")) {
                x64 = tag.getInt("X");
                y64 = tag.getInt("Y");
                positioned = true;
            }
            maximized = tag.getBoolean("Max");
        }

        boolean ready() { return viewport != null; }
        boolean maximized() { return maximized; }
        void toggleMaximized() { maximized = !maximized; }
        float x() { return maximized ? viewport.x() : viewport.x() + x64 * viewport.scale() / 64; }
        float y() { return maximized ? viewport.y() : viewport.y() + y64 * viewport.scale() / 64; }
        float scaleX() { return maximized ? viewport.scale() : viewport.appScale(); }
        float scaleY() { return maximized ? viewport.maximizedScale() : viewport.appScale(); }
        float localX(double x) { return (float) ((x - x()) / scaleX()); }
        float localY(double y) { return (float) ((y - y()) / scaleY()); }

        void move(double x, double y) {
            remember(viewport.clampAppX(x, 3, windowWidth - 6), viewport.clampAppY(y, 3));
        }
    }

    static void paintWindowButtons(GuiGraphics graphics, Font font, int right, boolean maximized) {
        paintWindowButtons(graphics, font, right, maximized, false, false);
    }

    static void paintWindowButtons(GuiGraphics graphics, Font font, int right, boolean maximized,
                                   boolean minimizePressed, boolean maximizePressed) {
        TrsSkin.button(graphics, font, "", right - 41, 6, 11, 11, true, minimizePressed);
        int offset = minimizePressed ? 1 : 0;
        TrsSkin.hline(graphics, right - 38 + offset, 13 + offset, 5, TrsSkin.BLACK);
        TrsSkin.button(graphics, font, "", right - 29, 6, 11, 11, true, maximizePressed);
        offset = maximizePressed ? 1 : 0;
        if (maximized) graphics.renderOutline(right - 25 + offset, 8 + offset, 5, 5, TrsSkin.BLACK);
        graphics.renderOutline(right - 27 + offset, (maximized ? 10 : 9) + offset, 6, 5, TrsSkin.BLACK);
    }

    static Viewport viewport(int width, int height) {
        var screen = monitor(width, height);
        return new Viewport(screen.scale(), screen.x(), screen.y());
    }

    static ComputerSkin.Monitor monitor(int width, int height) {
        if (TicketOfficeComputerPanel.renderingPhysicalFrame())
            return new ComputerSkin.Monitor(0, 0, width, height, 1, 0);
        return ComputerSkin.Monitor.fit(width, height, WIDTH, HEIGHT, true);
    }

    static void paintBehindWindow(GuiGraphics graphics, Font font, int width, int height, KuaYueOsSession session, KuaYueOsSession.Program active) {
        var viewport = monitor(width, height);
        viewport.draw(graphics);
        var minecraft = Minecraft.getInstance();
        var window = minecraft.getWindow();
        double mouseX = minecraft.mouseHandler.xpos() * width / window.getScreenWidth();
        double mouseY = minecraft.mouseHandler.ypos() * height / window.getScreenHeight();
        boolean mouseDown = GLFW.glfwGetMouseButton(window.getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(viewport.x(), viewport.y(), 0);
        pose.scale(viewport.scale(), viewport.scale(), 1);
        TrsSkin.rect(graphics, 0, 0, WIDTH, HEIGHT, TrsSkin.DESKTOP);
        paint(graphics, font, 0, 0, WIDTH, HEIGHT, session, active, false,
                (mouseX - viewport.x()) / viewport.scale(), (mouseY - viewport.y()) / viewport.scale(), mouseDown);
        pose.popPose();
        session.paintWindows(graphics, active);
    }

    static void paint(GuiGraphics graphics, Font font, int left, int top, int right, int bottom,
                      KuaYueOsSession session, KuaYueOsSession.Program active, boolean startOpen,
                      double mouseX, double mouseY, boolean mouseDown) {
        int desktopText = TrsSkin.WHITE;
        if (session.settings.enabled(KuaYueOsSettings.Feature.WALLPAPER)) {
            var wallpapers = KuaYueWallpapers.INSTANCE;
            wallpapers.paint(graphics, left, top, right - left, bottom - top - TASKBAR_HEIGHT);
        } else TrsSkin.rect(graphics, left, top, right - left, bottom - top - TASKBAR_HEIGHT, TrsSkin.DESKTOP);
        var drag = session.shortcutDrag();
        for (int slot = 0; slot < SHORTCUT_SLOTS; slot++) {
            int x = left + shortcutX(slot);
            int y = top + shortcutY(slot);
            boolean dropTarget = drag != null && drag.target() == slot && drag.source() != slot;
            boolean recycleTarget = dropTarget && drag.recycle();
            if (dropTarget) {
                if (recycleTarget) TrsSkin.rect(graphics, x + 2, y, SHORTCUT_WIDTH - 4, SHORTCUT_HEIGHT - 1, 0xCC254C91);
                TrsSkin.outline(graphics, x + 2, y, SHORTCUT_WIDTH - 4, SHORTCUT_HEIGHT - 1, TrsSkin.WHITE);
            }
            var program = session.shortcutAt(slot);
            var file = program == null ? session.desktopFile(slot) : null;
            if (program == null && file == null) continue;
            boolean selected = program != null ? session.isSelectedDesktopShortcut(program) : session.isSelectedDesktopFile(file);
            paintShortcut(graphics, font, x, y, program, file, selected || recycleTarget,
                    session.recycleHasItems(), desktopText);
            if (drag != null && drag.source() == slot) {
                TrsSkin.rect(graphics, x + SHORTCUT_ICON_X, y + SHORTCUT_ICON_Y, SHORTCUT_ICON, SHORTCUT_ICON, 0x66384D6A);
            }
        }
        if (drag != null) {
            var program = session.shortcutAt(drag.source());
            var file = program == null ? session.desktopFile(drag.source()) : null;
            if (program != null || file != null) {
                int x = left + Math.clamp(drag.x(), 0, right - left - SHORTCUT_WIDTH);
                int y = top + Math.clamp(drag.y(), 0, bottom - top - TASKBAR_HEIGHT - SHORTCUT_HEIGHT);
                TrsSkin.rect(graphics, x + 1, y, SHORTCUT_WIDTH - 2, SHORTCUT_HEIGHT - 1, 0x80687993);
                TrsSkin.outline(graphics, x + 1, y, SHORTCUT_WIDTH - 2, SHORTCUT_HEIGHT - 1,
                        drag.target() >= 0 ? TrsSkin.WHITE : 0xFFC4B3B3);
                paintShortcut(graphics, font, x, y, program, file, true, session.recycleHasItems(), desktopText);
            }
        }
        if (session.desktopMarquee() != null) session.desktopMarquee().paint(graphics, left, top, desktopText);
        int taskbar = bottom - TASKBAR_HEIGHT;
        if (!session.shortcutDragError().isEmpty()) {
            TrsSkin.text(graphics, font, session.shortcutDragError(), left + 8, taskbar - 12, desktopText);
        }
        KuaYueTaskbar.paint(graphics, font, left, taskbar, session, active, startOpen,
                mouseX - left, mouseY - taskbar, mouseDown);
    }

    private static void paintShortcut(GuiGraphics graphics, Font font, int x, int y,
                                      KuaYueOsSession.Program program, KuaYueFiles.Entry file, boolean selected,
                                      boolean recycleFull, int desktopText) {
        int iconX = x + SHORTCUT_ICON_X;
        int iconY = y + SHORTCUT_ICON_Y;
        String name;
        if (program != null) {
            if (program.equals(KuaYueOsSession.RECYCLE)) {
                paintIcon(graphics, iconX, iconY, SHORTCUT_ICON, recycleFull ? "recycle_full" : "recycle");
            } else {
                programIcon(graphics, iconX, iconY, program.icon(), SHORTCUT_ICON);
            }
            name = program.title();
        } else {
            paintIcon(graphics, iconX, iconY, SHORTCUT_ICON, file.kind().icon);
            name = file.name();
        }
        String label = font.plainSubstrByWidth(name, SHORTCUT_WIDTH - 4);
        if (selected) {
            int width = font.width(label);
            TrsSkin.rect(graphics, x + (SHORTCUT_WIDTH - width) / 2f - 1, y + SHORTCUT_LABEL_Y, width + 2, 10, TrsSkin.NAVY);
        }
        TrsSkin.textCentered(graphics, font, label, x + SHORTCUT_WIDTH / 2f, y + SHORTCUT_LABEL_Y + 1,
                selected ? TrsSkin.WHITE : desktopText);
    }

    static void paintShortcutDrop(GuiGraphics graphics, Font font, int slot, KuaYueOsSession.Program program,
                                  boolean recycleFull) {
        int x = shortcutX(slot);
        int y = shortcutY(slot);
        TrsSkin.focusDots(graphics, x + 1, y, SHORTCUT_WIDTH - 2, SHORTCUT_HEIGHT - 1, TrsSkin.WHITE);
        paintShortcut(graphics, font, x, y, program, null, true, recycleFull, TrsSkin.WHITE);
    }

    static int shortcutX(int slot) { return slot / SHORTCUT_ROWS * SHORTCUT_WIDTH; }

    static int shortcutY(int slot) { return SHORTCUT_TOP + slot % SHORTCUT_ROWS * SHORTCUT_HEIGHT; }

    static int shortcutCenterX(int slot) { return shortcutX(slot) + SHORTCUT_WIDTH / 2; }

    static int shortcutLabelY(int slot) { return shortcutY(slot) + SHORTCUT_LABEL_Y; }

    static KuaYueFiles.ShortcutPosition shortcutPosition(int slot) {
        return new KuaYueFiles.ShortcutPosition(slot / SHORTCUT_ROWS, slot % SHORTCUT_ROWS);
    }

    static int shortcutSlot(KuaYueFiles.ShortcutPosition position) {
        if (position == null || position.column() < 0 || position.column() >= SHORTCUT_COLUMNS
                || position.row() < 0 || position.row() >= SHORTCUT_ROWS) return -1;
        return position.column() * SHORTCUT_ROWS + position.row();
    }

    static boolean intersectsShortcut(KuaYueMarquee marquee, int slot) {
        int x = shortcutX(slot);
        int y = shortcutY(slot);
        return marquee.intersects(x + SHORTCUT_ICON_X, y + SHORTCUT_ICON_Y, SHORTCUT_ICON, SHORTCUT_ICON)
                || marquee.intersects(x + 2, y + SHORTCUT_LABEL_Y, SHORTCUT_WIDTH - 4, SHORTCUT_HEIGHT - SHORTCUT_LABEL_Y);
    }

    static int nearestShortcutSlot(int x, int y) {
        int column = Math.clamp(Math.round(x / (float) SHORTCUT_WIDTH), 0, SHORTCUT_COLUMNS - 1);
        int row = Math.clamp(Math.round((y - SHORTCUT_TOP) / (float) SHORTCUT_HEIGHT), 0, SHORTCUT_ROWS - 1);
        return column * SHORTCUT_ROWS + row;
    }

    static int shortcutDropSlot(Viewport viewport, double mouseX, double mouseY) {
        int x = (int) ((mouseX - viewport.x()) / viewport.scale()) - SHORTCUT_WIDTH / 2;
        int y = (int) ((mouseY - viewport.y()) / viewport.scale()) - SHORTCUT_HEIGHT / 2;
        return nearestShortcutSlot(x, y);
    }

    static int shortcutHit(Viewport viewport, double mouseX, double mouseY) {
        int slot = shortcutSlot(viewport, mouseX, mouseY);
        if (slot < 0) return -1;
        double x = (mouseX - viewport.x()) / viewport.scale() - shortcutX(slot);
        double y = (mouseY - viewport.y()) / viewport.scale() - shortcutY(slot);
        boolean onIcon = x >= SHORTCUT_ICON_X && x < SHORTCUT_ICON_X + SHORTCUT_ICON
                && y >= SHORTCUT_ICON_Y && y < SHORTCUT_ICON_Y + SHORTCUT_ICON;
        boolean onLabel = x >= 2 && x < SHORTCUT_WIDTH - 2 && y >= SHORTCUT_LABEL_Y && y < SHORTCUT_HEIGHT;
        return onIcon || onLabel ? slot : -1;
    }

    static int shortcutSlot(Viewport viewport, double mouseX, double mouseY) {
        double x = (mouseX - viewport.x()) / viewport.scale();
        double y = (mouseY - viewport.y()) / viewport.scale() - SHORTCUT_TOP;
        if (x < 0 || y < 0 || x >= SHORTCUT_COLUMNS * SHORTCUT_WIDTH
                || y >= SHORTCUT_ROWS * SHORTCUT_HEIGHT) return -1;
        return (int) (x / SHORTCUT_WIDTH) * SHORTCUT_ROWS + (int) (y / SHORTCUT_HEIGHT);
    }

    static void programIcon(GuiGraphics graphics, int x, int y, ResourceLocation icon, int size) {
        String kind = switch (icon.getPath()) {
            case "ticket_sale" -> "sale";
            case "ticket_refund" -> "refund";
            default -> icon.getPath();
        };
        if (icon.getNamespace().equals("kuayue") && ICON_KINDS.contains(kind)) {
            paintIcon(graphics, x, y, size, kind);
        } else {
            graphics.blit(icon, x, y, size, size, 0, 0, 16, 16, 16, 16);
        }
    }

    static void paintIcon(GuiGraphics g, int x, int y, int size, String kind) {
        if (smallIconOffsets == null) reloadIconOffsets(Minecraft.getInstance().getResourceManager());
        int index = iconIndex(kind);
        boolean large = size >= 24;
        int cell = large ? 32 : 16;
        int textureWidth = ICON_COLUMNS * cell;
        int textureHeight = ICON_ROWS * cell;
        var offset = (large ? largeIconOffsets : smallIconOffsets)[index];
        var pose = g.pose();
        pose.pushPose();
        pose.translate(offset.x() * size, offset.y() * size, 0);
        // Sample between texel centers so a neighboring atlas cell cannot bleed into the icon.
        g.blit(large ? ICONS_LARGE : ICONS_SMALL, x, y, size, size,
                index % ICON_COLUMNS * cell + 0.5f, index / ICON_COLUMNS * cell + 0.5f,
                cell - 1, cell - 1, textureWidth, textureHeight);
        pose.popPose();
    }

    static void reloadIconOffsets(ResourceManager resources) {
        largeIconOffsets = readIconOffsets(resources, ICONS_LARGE, 32);
        smallIconOffsets = readIconOffsets(resources, ICONS_SMALL, 16);
    }

    private static IconOffset[] readIconOffsets(ResourceManager resources, ResourceLocation texture, int cell) {
        var offsets = new IconOffset[ICON_KINDS.size()];
        java.util.Arrays.fill(offsets, IconOffset.ZERO);
        try (var stream = resources.open(texture); var pixels = NativeImage.read(stream)) {
            if (pixels.getWidth() != ICON_COLUMNS * cell || pixels.getHeight() != ICON_ROWS * cell) return offsets;
            for (int index = 0; index < offsets.length; index++) {
                int originX = index % ICON_COLUMNS * cell;
                int originY = index / ICON_COLUMNS * cell;
                int left = cell;
                int top = cell;
                int right = -1;
                int bottom = -1;
                for (int y = 0; y < cell; y++) {
                    for (int x = 0; x < cell; x++) {
                        if (pixels.getPixelRGBA(originX + x, originY + y) >>> 24 == 0) continue;
                        left = Math.min(left, x);
                        right = Math.max(right, x);
                        top = Math.min(top, y);
                        bottom = Math.max(bottom, y);
                    }
                }
                if (right >= left) {
                    float middle = (cell - 1) / 2f;
                    offsets[index] = new IconOffset((middle - (left + right) / 2f) / (cell - 1),
                            (middle - (top + bottom) / 2f) / (cell - 1));
                }
            }
        } catch (IOException ignored) {
            // Missing textures use the default alignment.
        }
        return offsets;
    }

    private static int iconIndex(String kind) {
        int index = ICON_KINDS.indexOf(kind);
        return index < 0 ? ICON_KINDS.indexOf("program") : index;
    }

}
