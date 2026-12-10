package cn.kycraft.kuayue.content.booking;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

final class KuaYueTaskbar {
    private static final int BUTTON_Y = 3, BUTTON_HEIGHT = 18;
    private static final int START_X = 3, START_WIDTH = 45;
    private static final int START_MARK_SIZE = 14, START_LABEL_GAP = 4;
    private static final String START_LABEL = "开始";
    private static final int LAUNCH_DIVIDER_X = START_X + START_WIDTH + 3;
    private static final int DESKTOP_X = LAUNCH_DIVIDER_X + 5, LAUNCH_WIDTH = 21;
    private static final int WEB_X = DESKTOP_X + LAUNCH_WIDTH + 1;
    private static final int TASK_DIVIDER_X = WEB_X + LAUNCH_WIDTH + 3;
    private static final int TASK_X = TASK_DIVIDER_X + 5, TASK_GAP = 2;
    private static final int TRAY_X = KuaYueDesktop.WIDTH - 119, TRAY_WIDTH = 116;
    private static final int SOUND_X = TRAY_X + 3, SOUND_WIDTH = 19;
    private static final int CLOCK_X = TRAY_X + TRAY_WIDTH - 37, CLOCK_WIDTH = 34;
    private static final ResourceLocation START_ICON =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/taskbar_start.png");
    private static final int START_TEXTURE_SIZE = 42;
    private static final ResourceLocation DESKTOP_ICON =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/taskbar_desktop.png");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    private KuaYueTaskbar() {}

    static boolean click(KuaYueOsSession session, double x, double y, Runnable openStart) {
        if (y < BUTTON_Y || y >= BUTTON_Y + BUTTON_HEIGHT) return false;
        if (contains(x, START_X, START_WIDTH)) openStart.run();
        else if (contains(x, DESKTOP_X, LAUNCH_WIDTH)) session.toggleShowDesktop();
        else if (contains(x, WEB_X, LAUNCH_WIDTH)) {
            if (session.available(KuaYueOsSession.WEB)) session.open(KuaYueOsSession.WEB);
        } else if (contains(x, SOUND_X, SOUND_WIDTH)) session.toggleSounds();
        else if (contains(x, CLOCK_X, CLOCK_WIDTH)) session.showCalendar();
        else {
            var program = taskAt(session, x);
            if (program == null) return false;
            session.open(program);
        }
        return true;
    }

    private static boolean contains(double x, int left, int width) {
        return x >= left && x < left + width;
    }

    private static int taskWidth(int count) {
        int space = TRAY_X - TASK_X - 4;
        return Math.clamp((space + TASK_GAP) / Math.max(1, count) - TASK_GAP, 1, 60);
    }

    private static int taskX(int slot, int width) {
        return TASK_X + slot * (width + TASK_GAP);
    }

    private static KuaYueOsSession.Program taskAt(KuaYueOsSession session, double x) {
        if (x < TASK_X || x >= TRAY_X) return null;
        int width = taskWidth((int) session.programs.stream().filter(session::isOpen).count());
        int slot = 0;
        for (var program : session.programs) {
            if (!session.isOpen(program)) continue;
            int left = taskX(slot++, width);
            if (left + width > TRAY_X - 4) break;
            if (contains(x, left, width)) return program;
        }
        return null;
    }

    static void paint(GuiGraphics g, Font font, int left, int top, KuaYueOsSession session,
                      KuaYueOsSession.Program active, boolean startOpen, double cursorX, double cursorY,
                      boolean mouseDown) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(left, top, 0);
        TrsSkin.rect(g, 0, 0, KuaYueDesktop.WIDTH, KuaYueDesktop.TASKBAR_HEIGHT, TrsSkin.SILVER);
        TrsSkin.hline(g, 0, 0, KuaYueDesktop.WIDTH, TrsSkin.WHITE);

        TrsSkin.button(g, font, "", START_X, BUTTON_Y, START_WIDTH, BUTTON_HEIGHT, true, startOpen);
        int startOffset = startOpen ? 1 : 0;
        int startContentWidth = START_MARK_SIZE + START_LABEL_GAP + font.width(START_LABEL);
        int startIconX = START_X + (START_WIDTH - startContentWidth) / 2 + startOffset;
        int startIconY = BUTTON_Y + (BUTTON_HEIGHT - START_MARK_SIZE) / 2 + startOffset;
        g.blit(START_ICON, startIconX, startIconY, START_MARK_SIZE, START_MARK_SIZE,
                0, 0, START_TEXTURE_SIZE, START_TEXTURE_SIZE, START_TEXTURE_SIZE, START_TEXTURE_SIZE);
        TrsSkin.textIn(g, font, START_LABEL, startIconX + START_MARK_SIZE + START_LABEL_GAP,
                BUTTON_Y + startOffset, BUTTON_HEIGHT, TrsSkin.BLACK);
        paintDivider(g, LAUNCH_DIVIDER_X);
        paintDivider(g, TASK_DIVIDER_X);

        double hoverX = cursorY >= BUTTON_Y && cursorY < BUTTON_Y + BUTTON_HEIGHT ? cursorX : -1;
        boolean desktopActive = session.showingDesktop();
        boolean desktopHover = contains(hoverX, DESKTOP_X, LAUNCH_WIDTH);
        boolean desktopPressed = desktopActive || (desktopHover && mouseDown);
        paintTile(g, DESKTOP_X, LAUNCH_WIDTH, desktopHover, desktopPressed);
        int desktopOffset = desktopPressed ? 1 : 0;
        g.blit(DESKTOP_ICON, DESKTOP_X + 2 + desktopOffset, BUTTON_Y + 1 + desktopOffset, 0, 0, 16, 16, 16, 16);

        boolean browserAvailable = session.available(KuaYueOsSession.WEB);
        boolean browserHover = contains(hoverX, WEB_X, LAUNCH_WIDTH);
        boolean browserPressed = browserAvailable && browserHover && mouseDown;
        paintTile(g, WEB_X, LAUNCH_WIDTH, browserHover && browserAvailable, browserPressed);
        int browserOffset = browserPressed ? 1 : 0;
        KuaYueDesktop.programIcon(g, WEB_X + 2 + browserOffset, BUTTON_Y + 1 + browserOffset, KuaYueOsSession.WEB.icon(), 16);
        if (!browserAvailable) TrsSkin.rect(g, WEB_X + 1, BUTTON_Y + 1, LAUNCH_WIDTH - 2, BUTTON_HEIGHT - 2, 0xA0C0C0C0);

        paintTasks(g, font, session, active);
        TrsSkin.sunken(g, TRAY_X, BUTTON_Y, TRAY_WIDTH, BUTTON_HEIGHT);
        boolean soundHover = contains(hoverX, SOUND_X, SOUND_WIDTH);
        boolean soundEnabled = session.settings.enabled(KuaYueOsSettings.Feature.SOUNDS);
        paintTile(g, SOUND_X, SOUND_WIDTH, soundHover, soundHover && mouseDown);
        int soundOffset = soundHover && mouseDown ? 1 : 0;
        paintSpeaker(g, SOUND_X + 2 + soundOffset, BUTTON_Y + 1 + soundOffset, soundEnabled);
        TrsSkin.vline(g, SOUND_X + SOUND_WIDTH + 1, BUTTON_Y + 3, BUTTON_HEIGHT - 6, TrsSkin.SILVER_DARK);
        int userX = SOUND_X + SOUND_WIDTH + 5;
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(session.user, CLOCK_X - userX - 2),
                userX, BUTTON_Y, BUTTON_HEIGHT, TrsSkin.BLACK);
        boolean clockHover = contains(hoverX, CLOCK_X, CLOCK_WIDTH);
        paintTile(g, CLOCK_X, CLOCK_WIDTH, clockHover, clockHover && mouseDown);
        TrsSkin.textInCentered(g, font, LocalTime.now().format(CLOCK), CLOCK_X + CLOCK_WIDTH / 2f,
                BUTTON_Y, BUTTON_HEIGHT, TrsSkin.BLACK);

        if (desktopHover) paintHint(g, font, DESKTOP_X, desktopActive ? "恢复窗口" : "返回桌面");
        else if (browserHover) paintHint(g, font, WEB_X, browserAvailable ? "浏览器" : "浏览器未安装");
        else if (soundHover) paintHint(g, font, SOUND_X, session.soundHint(soundEnabled));
        else if (clockHover) paintHint(g, font, CLOCK_X, "查看日期和月历");
        pose.popPose();
    }

    private static void paintTasks(GuiGraphics g, Font font, KuaYueOsSession session, KuaYueOsSession.Program active) {
        int slot = 0;
        int width = taskWidth((int) session.programs.stream().filter(session::isOpen).count());
        for (var program : session.programs) {
            if (!session.isOpen(program)) continue;
            int x = taskX(slot++, width);
            if (x + width > TRAY_X - 4) break;
            boolean pressed = program.equals(active);
            int offset = pressed ? 1 : 0;
            TrsSkin.button(g, font, "", x, BUTTON_Y, width, BUTTON_HEIGHT, true, pressed);
            int iconSize = Math.min(16, width - 4);
            if (iconSize <= 0) continue;
            int iconX = x + 2 + offset;
            int iconY = BUTTON_Y + (BUTTON_HEIGHT - iconSize) / 2 + offset;
            if (program.equals(KuaYueOsSession.RECYCLE)) {
                KuaYueDesktop.paintIcon(g, iconX, iconY, iconSize, session.recycleHasItems() ? "recycle_full" : "recycle");
            } else {
                KuaYueDesktop.programIcon(g, iconX, iconY, program.icon(), iconSize);
            }
            int textX = iconX + iconSize + 3;
            int textWidth = x + width - textX - 3;
            if (textWidth > 0) {
                TrsSkin.textIn(g, font, font.plainSubstrByWidth(program.title(), textWidth),
                        textX, BUTTON_Y + offset, BUTTON_HEIGHT, TrsSkin.BLACK);
            }
        }
    }

    private static void paintDivider(GuiGraphics g, int x) {
        TrsSkin.vline(g, x, BUTTON_Y, BUTTON_HEIGHT, TrsSkin.SILVER_DARK);
        TrsSkin.vline(g, x + 1, BUTTON_Y, BUTTON_HEIGHT, TrsSkin.WHITE);
    }

    private static void paintTile(GuiGraphics g, int x, int width, boolean hover, boolean pressed) {
        if (pressed) TrsSkin.sunken(g, x, BUTTON_Y, width, BUTTON_HEIGHT);
        else if (hover) TrsSkin.raised(g, x, BUTTON_Y, width, BUTTON_HEIGHT);
    }

    private static void paintSpeaker(GuiGraphics g, int x, int y, boolean enabled) {
        KuaYueDesktop.paintIcon(g, x, y, 16, enabled ? "volume" : "volume_muted");
    }

    private static void paintHint(GuiGraphics g, Font font, int anchorX, String hint) {
        int width = font.width(hint) + 8;
        int x = Math.min(anchorX, KuaYueDesktop.WIDTH - width - 3);
        TrsSkin.rect(g, x, -17, width, 15, TrsSkin.TICKET_PAPER);
        TrsSkin.outline(g, x, -17, width, 15, TrsSkin.SILVER_DARKER);
        TrsSkin.textIn(g, font, hint, x + 4, -17, 15, TrsSkin.BLACK);
    }
}
