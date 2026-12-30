package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.content.booking.KuaYueFiles;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.math.Size;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;
import com.mojang.math.Axis;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/** Startup, local logon and desktop shell, styled as a turn-of-the-century workstation. */
final class KuaYueOsScreen extends ModularUIScreen {
    enum Page { BOOT, LOADING, LOGIN, CREATE, SIGNING_IN, DESKTOP, SHUTTING_DOWN, POWER_OFF }

    private enum PowerAction {
        SHUT_DOWN("关机", "结束当前会话并关闭工作台。", "完成后返回 Minecraft。"),
        RESTART("重新启动", "结束当前会话并重新启动工作台。", "启动后需要重新登录。"),
        LOG_OFF("注销", "结束当前用户的会话。", "返回登录窗口，可换用其他账户。");

        final String label;
        final String description;
        final String result;

        PowerAction(String label, String description, String result) {
            this.label = label;
            this.description = description;
            this.result = result;
        }
    }

    private static final int W = 480;
    private static final int H = 360;
    private static final int LOGON_X = 106;
    private static final int LOGON_Y = 83;
    private static final int LOGON_W = 268;
    private static final int FIELD_X = 190;
    private static final int FIELD_Y = 153;
    private static final int FIELD_W = 165;
    private static final int FIELD_STEP = 24;
    private static final int MENU_W = 141;
    private static final int MENU_SIDEBAR = 23;
    private static final int MENU_ROW = 23;
    private static final int SUBMENU_W = 117;
    private enum StartItem {
        PROGRAMS("程序", "programs"), DOCUMENTS("我的文档", "documents"),
        FILES("文件管理器", KuaYueOsSession.FILE_MANAGER), NOTEPAD("记事本", KuaYueOsSession.NOTEPAD),
        PAINT("画图", KuaYueOsSession.PAINT), WEB("浏览器", KuaYueOsSession.WEB),
        CONTROL("控制面板", KuaYueOsSession.CONTROL_PANEL),
        RUN("运行…", "run"), LOG_OFF("注销…", "logoff"), SHUT_DOWN("关闭系统…", "power");

        final String label;
        final String icon;
        final KuaYueOsSession.Program program;

        StartItem(String label, String icon) {
            this.label = label;
            this.icon = icon;
            this.program = null;
        }

        StartItem(String label, KuaYueOsSession.Program program) {
            this.label = label;
            this.icon = null;
            this.program = program;
        }
    }
    private static final int WORKSPACE = 0xFF285A62;
    private static final int SIGN_IN_TICKS = 34;
    private static final int LOG_OFF_TICKS = 80;
    private static final int POWER_OFF_TICKS = 16;
    private static final int MEMORY_KB = 512 * 1024;
    private static final ResourceLocation MENU_WORDMARK =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/os_menu_wordmark.png");
    private static final ResourceLocation WORDMARK =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/os_kuayue_wordmark_black.png");
    private static final ResourceLocation BOOT_ART =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/os_boot_professional.png");
    private static final int POWER_X = 91;
    private static final int POWER_Y = 99;
    private static final int POWER_W = 298;
    private static final int POWER_FIELD_X = 142;
    private static final int POWER_FIELD_Y = 179;
    private static final int POWER_FIELD_W = 230;
    private static final int POWER_FIELD_H = 18;
    private static final int POWER_BUTTON_Y = 239;

    private final KuaYueOsSession session;
    private final KuaYueOsSession.Program requestedProgram;
    private final StringBuilder password = new StringBuilder();
    private final StringBuilder repeatedPassword = new StringBuilder();
    private Page page;
    private String username = "";
    private String message = "";
    private int field;
    private int startupTicks;
    private final KuaYueBootMode bootMode;
    private final KuaYueStopCode simulatedStop;
    /** Let the boot console appear for a moment before the machine stops, as a real 0x7B does. */
    private static final int STOP_DELAY = 12;
    private boolean stopShown;
    private final float[] consoleProgress;
    private final float[] splashProgress;
    private boolean startOpen;
    private boolean programsOpen;
    private boolean confirmingShutdown;
    private PowerAction powerAction = PowerAction.SHUT_DOWN;
    private int shutdownStatusTicks;
    private boolean powerListOpen;
    private boolean powerHelp;
    private int menuIndex = -1;
    private int programIndex = -1;
    private int programOffset;
    private final List<StartItem> startItems;
    private final List<ProgramMenuEntry> programEntries;
    private int folderIndex = -1;
    private int folderProgramIndex = -1;
    private int folderOffset;
    private record StartShortcutPress(KuaYueOsSession.Program program, double x, double y) { }
    private StartShortcutPress startShortcutPress;
    private boolean draggingStartShortcut;
    private KuaYueContextMenu desktopMenu;
    private float desktopMenuX;
    private float desktopMenuY;
    private int requestedMenuSlot = -1;
    private boolean desktopMenuRequested;
    private String desktopNotice = "";
    private static final int DESKTOP_RENAME_WIDTH = 144;
    private KuaYueFileRename desktopRename;
    private enum ShellDialog { RUN, VERSION, SYSTEM_PROPERTIES, PERSONALIZATION, EMPTY_RECYCLE, CALENDAR }
    private static final int RECYCLE_PROMPT_WIDTH = 246;
    private static final int RECYCLE_PROMPT_HEIGHT = 111;
    private static final int RECYCLE_PROMPT_X = (W - RECYCLE_PROMPT_WIDTH) / 2;
    private static final int RECYCLE_PROMPT_Y = (H - KuaYueDesktop.TASKBAR_HEIGHT - RECYCLE_PROMPT_HEIGHT) / 2;
    private static final int RECYCLE_CONFIRM_X = RECYCLE_PROMPT_X + 78;
    private static final int RECYCLE_CANCEL_X = RECYCLE_PROMPT_X + 156;
    private static final int RECYCLE_BUTTON_Y = RECYCLE_PROMPT_Y + 75;
    private ShellDialog shellDialog;
    private TrsSkin.ButtonPress shellButtonPress;
    private static final int ABOUT_WIDTH = 306;
    private static final int ABOUT_HEIGHT = 187;
    private int aboutX = 87;
    private int aboutY = 83;
    private boolean draggingAbout;
    private float aboutGrabX;
    private float aboutGrabY;
    private final KuaYuePersonalization personalization = new KuaYuePersonalization();
    private final KuaYueCalendar calendar = new KuaYueCalendar();
    private final String registrationNumber = createRegistrationNumber();
    private Screen shellReturn;
    private final KuaYueTextField runInput = new KuaYueTextField(80);
    private String runError = "";

    private record ProgramMenuEntry(String label, KuaYueOsSession.Program program,
                                    List<KuaYueOsSession.Program> children) {
        boolean isFolder() { return program == null; }
    }

    private static List<ProgramMenuEntry> programEntries(List<KuaYueOsSession.Program> programs) {
        var folders = new java.util.LinkedHashMap<String, List<KuaYueOsSession.Program>>();
        for (var program : programs) {
            if (!program.folder().isEmpty()) {
                folders.computeIfAbsent(program.folder(), key -> new java.util.ArrayList<>()).add(program);
            }
        }
        var entries = new java.util.ArrayList<ProgramMenuEntry>();
        for (var program : programs) {
            if (program.equals(KuaYueOsSession.COMPUTER) || program.equals(KuaYueOsSession.RECYCLE)) continue;
            if (program.folder().isEmpty()) {
                entries.add(new ProgramMenuEntry(program.title(), program, List.of()));
            } else {
                var children = folders.remove(program.folder());
                if (children != null) entries.add(new ProgramMenuEntry(program.folder(), null, List.copyOf(children)));
            }
        }
        return List.copyOf(entries);
    }
    private float scale;
    private float originX;
    private float originY;
    private float pointerX;
    private float pointerY;
    private boolean mouseDown;

    KuaYueOsScreen(KuaYueOsSession session, Page page, KuaYueOsSession.Program requestedProgram) {
        super(ModularUI.of(UI.of(new UIElement(), List.of(),
                screen -> Size.of(Math.max(1, screen.width), Math.max(1, screen.height)))),
                Component.literal("KuaYueOS2000"));
        this.session = session;
        startItems = java.util.Arrays.stream(StartItem.values())
                .filter(item -> item.program == null || session.available(item.program)).toList();
        programEntries = programEntries(session.programs.stream().filter(session::available).toList());
        this.page = page;
        bootMode = session.settings.bootMode();
        var random = ThreadLocalRandom.current();
        simulatedStop = page == Page.BOOT
                ? KuaYueStopCode.atBoot(bootMode, session.consumeRecoveryBoot(), session.settings.forcedStop(), random)
                : null;
        consoleProgress = page == Page.BOOT ? KuaYueBootMode.progressFrames(bootMode.consoleTicks, random) : null;
        splashProgress = page == Page.BOOT ? KuaYueBootMode.progressFrames(bootMode.splashTicks, random) : null;
        this.requestedProgram = requestedProgram;
        modularUI.setTickWhileRending(false);
        modularUI.shouldCloseOnEsc(false);
        if (page == Page.LOGIN) prepareLogon();
    }

    float monitorLightIntensity() {
        return switch (page) {
            case BOOT -> .5f;
            case LOADING -> 3.2f;
            case POWER_OFF -> 0;
            default -> 2.0f;
        };
    }

    @Override
    public void init() {
        clearStartShortcutPress();
        shellButtonPress = null;
        draggingAbout = false;
        var root = modularUI.ui.rootElement;
        root.layout(layout -> layout.setWidth(Math.max(1, width)).setHeight(Math.max(1, height)));
        root.style(style -> style.backgroundTexture(new DesktopCanvas()));
        super.init();
        var viewport = KuaYueDesktop.viewport(width, height);
        scale = viewport.scale();
        originX = viewport.x();
        originY = viewport.y();
        if (desktopMenuRequested) {
            desktopMenuRequested = false;
            createDesktopMenu(requestedMenuSlot);
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // The OS canvas paints its own background inside the desktop viewport.
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    boolean belongsTo(KuaYueOsSession session) { return this.session == session; }

    @Override
    public void tick() {
        super.tick();
        if (page == Page.BOOT) {
            startupTicks++;
            if (simulatedStop != null && !stopShown && startupTicks >= bootMode.consoleStart() + STOP_DELAY) {
                stopShown = true;
                KuaYueOsRecovery.simulated(session, simulatedStop);
            } else if (startupTicks >= bootMode.loadingStart()) {
                startupTicks = 0;
                page = Page.LOADING;
            }
        } else if (page == Page.LOADING && ++startupTicks >= bootMode.loadingTicks()) {
            session.finishBoot(requestedProgram);
        } else if (page == Page.SIGNING_IN && ++startupTicks >= SIGN_IN_TICKS) {
            KuaYueOsSound.STARTUP.play();
            session.open(requestedProgram);
        } else if (page == Page.SHUTTING_DOWN && ++startupTicks >= shutdownStatusTicks) {
            if (powerAction == PowerAction.LOG_OFF) {
                session.logOff();
            } else {
                startupTicks = 0;
                page = Page.POWER_OFF;
            }
        } else if (page == Page.POWER_OFF && ++startupTicks >= POWER_OFF_TICKS) {
            if (powerAction == PowerAction.RESTART) session.restart();
            else session.shutDown();
        }
    }

    private final class DesktopCanvas extends ColorRectTexture {
        DesktopCanvas() { super(0x00000000); }

        @Override
        public ColorRectTexture copy() { return new DesktopCanvas(); }

        @Override
        protected void drawInternal(GuiGraphics graphics, float mouseX, float mouseY, float x, float y,
                                    float width, float height, float partialTick) {
            pointerX = (mouseX - originX) / scale;
            pointerY = (mouseY - originY) / scale;
            mouseDown = GLFW.glfwGetMouseButton(minecraft.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT)
                    == GLFW.GLFW_PRESS;
            paint(graphics, partialTick);
        }
    }

    // The public CRT shares the shell renderer but never reads a bystander's pointer or ticks an app.
    void paintMonitor(GuiGraphics g, float partialTick) {
        pointerX = pointerY = -1;
        mouseDown = false;
        paint(g, partialTick);
    }

    private void paint(GuiGraphics g, float partialTick) {
        KuaYueDesktop.monitor(width, height).draw(g);
        int background = switch (page) {
            case BOOT -> startupTicks < bootMode.splashStart() ? TrsSkin.BLACK : TrsSkin.WHITE;
            case POWER_OFF -> TrsSkin.BLACK;
            default -> TrsSkin.DESKTOP;
        };
        var pose = g.pose();
        pose.pushPose();
        pose.translate(originX, originY, 0);
        pose.scale(scale, scale, 1);
        TrsSkin.rect(g, 0, 0, W, H, background);
        switch (page) {
            case BOOT -> paintBoot(g, partialTick);
            case LOADING, SIGNING_IN, SHUTTING_DOWN -> paintStartupStatus(g, partialTick);
            case LOGIN, CREATE -> paintLogon(g);
            case DESKTOP -> paintDesktop(g);
            case POWER_OFF -> { }
        }
        if (page == Page.DESKTOP) {
            pose.popPose();
            session.paintWindows(g, null);
            pose.pushPose();
            pose.translate(originX, originY, 200);
            pose.scale(scale, scale, 1);
            paintDesktopRename(g);
            if (startOpen) paintStartMenu(g);
            if (draggingStartShortcut) {
                var viewport = KuaYueDesktop.viewport(width, height);
                var program = startShortcutPress.program();
                int slot = session.startShortcutDropSlot(viewport, originX + pointerX * scale, originY + pointerY * scale, program);
                if (slot >= 0) KuaYueDesktop.paintShortcutDrop(g, font, slot, program, session.recycleHasItems());
            }
            if (!desktopNotice.isEmpty()) {
                TrsSkin.text(g, font, font.plainSubstrByWidth(desktopNotice, W - 16), 8, taskbarY() - 10, TrsSkin.WHITE);
            }
            if (desktopMenu != null) desktopMenu.paint(g, font);
            if (shellDialog != null) paintShellDialog(g);
        }
        if (confirmingShutdown) paintShutdown(g);
        pose.popPose();
    }

    private void paintBoot(GuiGraphics g, float partialTick) {
        if (startupTicks < bootMode.consoleStart()) {
            paintBios(g);
            return;
        }
        if (startupTicks < bootMode.splashStart()) {
            paintBootConsole(g);
            return;
        }
        g.blit(BOOT_ART, 0, 0, W, 315, 0, 0, 1536, 1024, 1536, 1024);
        var subtitlePose = g.pose();
        subtitlePose.pushPose();
        subtitlePose.translate(421, 264, 0);
        subtitlePose.scale(1.3f, 1.3f, 1);
        TrsSkin.textRight(g, font, "基于KY技术构建", 0, 0, TrsSkin.BLACK);
        subtitlePose.popPose();
        paintWordmark(g, W - 108, 14, 94);
        TrsSkin.rect(g, 0, 315, W, H - 315, 0xFFC0C0C0);
        int splashTicks = startupTicks - bootMode.splashStart();
        paintStatusBand(g, 0, 312, W, 3, (splashTicks + partialTick) / 70f);
        String status = "正在启动...";
        int progressWidth = 140;
        int statusWidth = font.width(status);
        int gap = 9;
        int statusX = (W - statusWidth - gap - progressWidth) / 2;
        int progressX = statusX + statusWidth + gap;
        TrsSkin.textIn(g, font, status, statusX, 324, 12, TrsSkin.BLACK);
        TrsSkin.textCentered(g, font, "版权所有(C) 2026 KuaYue Team", W / 2f, 342, TrsSkin.BLACK);
        TrsSkin.sunken(g, progressX, 324, progressWidth, 12);
        int filled = (int) (splashProgress[splashTicks] * 17);
        for (int index = 0; index < filled; index++) {
            TrsSkin.rect(g, progressX + 3 + index * 8, 327, 6, 6, 0xFF00289E);
        }
    }

    private void paintBios(GuiGraphics g) {
        int textColor = TrsSkin.SILVER_LIGHT;
        int readyColor = 0xFF9CCA9B;
        paintPostLine(g, "KuaYue BIOS v5.0   Power-On Self-Test", 18, TrsSkin.WHITE);
        paintPostLine(g, "Copyright (C) 2026 KuaYue Team", 32, textColor);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(412, 22, 0);
        pose.scale(3, 3, 1);
        TrsSkin.textCentered(g, font, "KY", 0, 0, 0xFFFFDB84);
        pose.popPose();
        TrsSkin.hline(g, 374, 51, 76, readyColor);
        TrsSkin.textCentered(g, font, "FIRMWARE", 412, 57, readyColor);

        if (startupTicks >= 12) paintPostLine(g, "System Board : KY-586 Station PC", 60, textColor);
        if (startupTicks >= 34) paintPostLine(g, "Processor    : KY-586", 88, textColor);
        if (startupTicks < bootMode.biosTicks) return;

        int memoryElapsed = startupTicks - bootMode.biosTicks;
        int scanTicks = bootMode.memoryTicks - 12;
        int tested = Math.min(128, memoryElapsed * 128 / scanTicks) * (MEMORY_KB / 128);
        paintPostLine(g, String.format(Locale.ROOT, "Memory Test  : %6d KB%s", tested,
                tested == MEMORY_KB ? " OK" : ""), 102, textColor);
        int diskElapsed = startupTicks - bootMode.diskStart();
        if (diskElapsed < 0) return;
        boolean diskReady = diskElapsed >= bootMode.diskTicks - 20;
        paintPostLine(g, "Keyboard and video ........ OK", 130, textColor);
        paintPostLine(g, "Storage controller ....... OK", 144, textColor);
        long capacity = session.usesMonitor() ? cn.kycraft.kuayue.storage.ComputerDisks.capacityBytes()
                : KuaYueFiles.SYSTEM_DISK_CAPACITY;
        String diskSize = capacity == 0 ? "Unlimited" : (capacity >> 20) + " MiB";
        String diskStatus = diskReady ? "OK" : "Testing" + ".".repeat(1 + diskElapsed / 12 % 3);
        paintPostLine(g, "Hard Disk C: : " + diskSize + "   " + diskStatus, 172, textColor);
        if (diskReady) {
            paintPostLine(g, "Floppy A:    : No disk", 186, textColor);
            paintPostLine(g, "Booting from hard disk...", 214, readyColor);
        }
    }

    private void paintPostLine(GuiGraphics g, String line, int y, int color) {
        int cell = font.width("W") + 1;
        for (int index = 0; index < line.length(); index++) {
            char character = line.charAt(index);
            if (character != ' ') TrsSkin.textCentered(g, font, String.valueOf(character),
                    16 + (index + 0.5f) * cell, y, color);
        }
    }

    private void paintBootConsole(GuiGraphics g) {
        TrsSkin.textCentered(g, font, "正在启动 KuaYueOS2000...", W / 2f, 301, TrsSkin.SILVER_LIGHT);
        int cellWidth = Math.max(font.width(">"), font.width("="));
        int cells = (W - 12) / cellWidth;
        int filled = 1 + (int) (consoleProgress[startupTicks - bootMode.consoleStart()] * (cells - 1));
        float firstCell = (W - (cells - 1) * cellWidth) / 2f;
        for (int index = 0; index < cells; index++) {
            TrsSkin.textCentered(g, font, index < filled ? ">" : "=",
                    firstCell + index * cellWidth, 318, TrsSkin.SILVER_LIGHT);
        }
    }

    private void paintStartupStatus(GuiGraphics g, float partialTick) {
        if (page == Page.SHUTTING_DOWN && startupTicks < 5) return;
        frame(g, LOGON_X, 126, LOGON_W, 87, "KuaYueOS2000");
        paintBrandBanner(g, LOGON_X + 2, 145, LOGON_W - 4, 39);
        paintStatusBand(g, LOGON_X + 2, 184, LOGON_W - 4, 2, (startupTicks + partialTick) / 24f);
        String status = switch (page) {
            case LOADING -> "正在准备登录…";
            case SHUTTING_DOWN -> powerAction == PowerAction.LOG_OFF ? "正在注销…" : "正在关闭 KuaYueOS2000…";
            default -> "正在加载用户桌面…";
        };
        TrsSkin.text(g, font, status, LOGON_X + 12, 194, TrsSkin.BLACK);
    }

    static void paintStatusBand(GuiGraphics g, int x, int y, int width, int height, float cycles) {
        int navy = 0xFF183775;
        int highlight = 0xFF419BD9;
        float center = cycles - (float) Math.floor(cycles);
        for (int offset = 0; offset < width; offset += 2) {
            float distance = Math.abs(offset / (float) width - center);
            distance = Math.min(distance, 1 - distance);
            float intensity = Math.clamp((0.28f - distance) / 0.16f, 0f, 1f);
            TrsSkin.rect(g, x + offset, y, Math.min(2, width - offset), height,
                    TrsSkin.blend(navy, highlight, intensity));
        }
    }

    private void paintLogon(GuiGraphics g) {
        boolean creating = page == Page.CREATE;
        frame(g, LOGON_X, LOGON_Y, LOGON_W, 198,
                creating ? "新建本机用户" : "登录到 KuaYueOS2000");
        paintBrandBanner(g, LOGON_X + 2, LOGON_Y + 20, LOGON_W - 4, 38);
        logonField(g, "用户名", username, 0);
        logonField(g, "密码", "*".repeat(password.length()), 1);
        if (creating) {
            logonField(g, "确认密码", "*".repeat(repeatedPassword.length()), 2);
        } else if (session.users().size() > 1) {
            TrsSkin.button(g, font, "用户 >", 121, 204, 64, 17, true, pressed(121, 204, 64, 17));
        } else if (requestedProgram != null) {
            TrsSkin.text(g, font, "登录后打开 " + requestedProgram.title(), 121, 207, TrsSkin.NAVY);
        }
        String hint = message.isEmpty() ? session.accountError : message;
        TrsSkin.text(g, font, font.plainSubstrByWidth(hint, 238), 121, 230, TrsSkin.RED);
        TrsSkin.hline(g, 115, 242, 250, TrsSkin.SILVER_DARK);
        button(g, creating ? "创建并登录" : "登录", 121, 251, 75, 18, true);
        button(g, creating ? "返回" : "新建用户", 203, 251, 75, 18, false);
        button(g, "退出", 285, 251, 70, 18, false);
    }

    private void logonField(GuiGraphics g, String label, String value, int index) {
        int y = FIELD_Y + index * FIELD_STEP;
        TrsSkin.textInRight(g, font, label, FIELD_X - 7, y, 18, TrsSkin.BLACK);
        TrsSkin.sunken(g, FIELD_X, y, FIELD_W, 18);
        TrsSkin.rect(g, FIELD_X + 1, y + 1, FIELD_W - 2, 16, TrsSkin.FIELD_BG);
        String visible = font.plainSubstrByWidth(value, FIELD_W - 10, true);
        TrsSkin.textIn(g, font, visible, FIELD_X + 4, y, 18, TrsSkin.BLACK);
        if (field == index && System.currentTimeMillis() / 500 % 2 == 0) {
            TrsSkin.vline(g, FIELD_X + 4 + font.width(visible), y + 4, 10, TrsSkin.NAVY);
        }
    }

    private void paintDesktop(GuiGraphics g) {
        boolean taskbarInteractive = shellDialog == null && !confirmingShutdown && desktopMenu == null;
        KuaYueDesktop.paint(g, font, desktopLeft(), desktopTop(), desktopRight(), desktopBottom(),
                session, null, startOpen, pointerX, taskbarInteractive ? pointerY : -1, mouseDown);
    }

    private void paintStartMenu(GuiGraphics g) {
        int x = startMenuX();
        int top = startMenuY();
        int height = startItems.size() * MENU_ROW + 4;
        paintMenuPanel(g, x, top, MENU_W, height);
        g.fillGradient(x + 2, top + 2, x + MENU_SIDEBAR, top + height - 2, 0xFF08090E, 0xFF1017A4);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x + 5, top + height - 6, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(-90));

        int markWidth = Math.min(200, height - 12);
        g.blit(MENU_WORDMARK, 0, (15 - Math.round(markWidth * 54f / 722)) / 2,
                markWidth, Math.round(markWidth * 54f / 722), 0, 0, 722, 54, 722, 54);
        pose.popPose();
        int rowX = x + MENU_SIDEBAR;
        int rowWidth = MENU_W - MENU_SIDEBAR - 2;
        for (int index = 0; index < startItems.size(); index++) {
            var item = startItems.get(index);
            int y = top + 2 + index * MENU_ROW;
            boolean selected = menuIndex == index;
            if (selected) TrsSkin.rect(g, rowX, y, rowWidth, MENU_ROW, TrsSkin.NAVY);
            if (item == StartItem.LOG_OFF) TrsSkin.hline(g, rowX + 2, y, rowWidth - 4, TrsSkin.SILVER_DARK);
            int color = selected ? TrsSkin.WHITE : TrsSkin.BLACK;
            if (item.program != null) {
                KuaYueDesktop.programIcon(g, rowX + 4, y + 3, item.program.icon(), 16);
            } else {
                KuaYueDesktop.paintIcon(g, rowX + 4, y + 3, 16, item.icon);
            }
            if (item == StartItem.PROGRAMS) TrsSkin.textInRight(g, font, "►", x + MENU_W - 7, y, MENU_ROW, color);
            TrsSkin.textIn(g, font, item.label, rowX + 24, y, MENU_ROW, color);
        }
        if (programsOpen) paintProgramsMenu(g);
    }

    private void paintMenuPanel(GuiGraphics g, int x, int y, int width, int height) {
        TrsSkin.rect(g, x, y, width, height, TrsSkin.SILVER);
        TrsSkin.raised(g, x, y, width, height);
    }

    private void paintProgramsMenu(GuiGraphics g) {
        int x = programsMenuX();
        int top = programsMenuY();
        int shown = visibleProgramRows();
        paintMenuPanel(g, x, top, SUBMENU_W, shown * MENU_ROW + 4);
        for (int row = 0; row < shown; row++) {
            int index = programOffset + row;
            var entry = programEntries.get(index);
            paintProgramRow(g, x, top + 2 + row * MENU_ROW, entry.label(), entry.program(),
                    programIndex == index || folderIndex == index);
        }
        if (folderIndex < 0) return;
        var children = folderPrograms();
        int folderX = folderMenuX();
        int folderY = folderMenuY();
        paintMenuPanel(g, folderX, folderY, SUBMENU_W, visibleRows(children.size()) * MENU_ROW + 4);
        for (int row = 0; row < visibleRows(children.size()); row++) {
            int index = folderOffset + row;
            var program = children.get(index);
            paintProgramRow(g, folderX, folderY + 2 + row * MENU_ROW, program.title(), program,
                    folderProgramIndex == index);
        }
    }

    private void paintProgramRow(GuiGraphics g, int x, int y, String title, KuaYueOsSession.Program program,
                                 boolean selected) {
        if (selected) TrsSkin.rect(g, x + 2, y, SUBMENU_W - 4, MENU_ROW, TrsSkin.NAVY);
        int color = selected ? TrsSkin.WHITE : TrsSkin.BLACK;
        if (program == null) {
            KuaYueDesktop.paintIcon(g, x + 7, y + 4, 14, "folder");
            TrsSkin.textInRight(g, font, "►", x + SUBMENU_W - 6, y, MENU_ROW, color);
        } else {
            KuaYueDesktop.programIcon(g, x + 7, y + 4, program.icon(), 14);
        }
        int titleWidth = SUBMENU_W - (program == null ? 43 : 31);
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(title, titleWidth), x + 27, y, MENU_ROW, color);
    }

    private int desktopLeft() { return 0; }
    private int desktopRight() { return W; }
    private int desktopTop() { return 0; }
    private int desktopBottom() { return H; }
    private int taskbarY() { return desktopBottom() - KuaYueDesktop.TASKBAR_HEIGHT; }
    private int startMenuX() { return desktopLeft(); }
    private int startMenuY() { return taskbarY() - startItems.size() * MENU_ROW - 4; }
    private static int visibleRows(int count) { return Math.min(12, count); }
    private int visibleProgramRows() { return visibleRows(programEntries.size()); }

    private List<KuaYueOsSession.Program> folderPrograms() { return programEntries.get(folderIndex).children(); }
    private int folderMenuX() { return programsMenuX() + SUBMENU_W - 2; }
    private int folderMenuY() {
        int parentY = programsMenuY() + (folderIndex - programOffset) * MENU_ROW;
        return Math.max(desktopTop(), Math.min(parentY, taskbarY() - visibleRows(folderPrograms().size()) * MENU_ROW - 4));
    }

    private int programsMenuY() {
        return Math.min(startMenuY(), taskbarY() - visibleProgramRows() * MENU_ROW - 4);
    }
    private int programsMenuX() { return startMenuX() + MENU_W - 2; }

    private void paintShutdown(GuiGraphics g) {
        TrsSkin.rect(g, 0, 0, W, H, 0x43000000);
        frame(g, POWER_X, POWER_Y, POWER_W, 167, "关闭 KuaYueOS2000");
        int closeX = POWER_X + POWER_W - 16;
        TrsSkin.closeButton(g, closeX, POWER_Y + 4, 12, 11, pressed(closeX, POWER_Y + 4, 12, 11));
        paintBrandBanner(g, POWER_X + 2, POWER_Y + 18, POWER_W - 4, 36);
        TrsSkin.hline(g, POWER_X + 2, POWER_Y + 54, POWER_W - 4, WORKSPACE);

        KuaYueDesktop.paintIcon(g, POWER_X + 16, 164, 25, "power");
        TrsSkin.text(g, font, "希望工作台做什么？", POWER_FIELD_X, 164, TrsSkin.BLACK);
        TrsSkin.sunken(g, POWER_FIELD_X, POWER_FIELD_Y, POWER_FIELD_W, POWER_FIELD_H);
        TrsSkin.rect(g, POWER_FIELD_X + 2, POWER_FIELD_Y + 2, POWER_FIELD_W - 22, 14, TrsSkin.NAVY);
        TrsSkin.textIn(g, font, powerAction.label, POWER_FIELD_X + 5, POWER_FIELD_Y, POWER_FIELD_H, TrsSkin.WHITE);
        TrsSkin.focusDots(g, POWER_FIELD_X + 3, POWER_FIELD_Y + 3, POWER_FIELD_W - 24, 12, TrsSkin.WHITE);
        int arrowX = POWER_FIELD_X + POWER_FIELD_W - 19;
        TrsSkin.button(g, font, "v", arrowX, POWER_FIELD_Y + 1, 18, 16, true, powerListOpen);
        TrsSkin.text(g, font, powerAction.description, POWER_FIELD_X, 207, TrsSkin.BLACK);
        TrsSkin.text(g, font, powerHelp ? powerAction.result : "", POWER_FIELD_X, 221, TrsSkin.SILVER_DARKER);
        button(g, "确定", 170, POWER_BUTTON_Y, 66, 18, true);
        button(g, "取消", 241, POWER_BUTTON_Y, 66, 18, false);
        button(g, "帮助[H]", 312, POWER_BUTTON_Y, 66, 18, false);
        if (powerListOpen) {
            var choices = powerChoices();
            int listY = POWER_FIELD_Y + POWER_FIELD_H;
            TrsSkin.rect(g, POWER_FIELD_X, listY, POWER_FIELD_W, choices.size() * POWER_FIELD_H, TrsSkin.FIELD_BG);
            TrsSkin.outline(g, POWER_FIELD_X, listY, POWER_FIELD_W, choices.size() * POWER_FIELD_H, TrsSkin.BLACK);
            for (int index = 0; index < choices.size(); index++) {
                var choice = choices.get(index);
                int y = listY + index * POWER_FIELD_H;
                boolean selected = powerAction == choice;
                if (selected) TrsSkin.rect(g, POWER_FIELD_X + 1, y + 1, POWER_FIELD_W - 2, POWER_FIELD_H - 2, TrsSkin.NAVY);
                TrsSkin.textIn(g, font, choice.label, POWER_FIELD_X + 5, y, POWER_FIELD_H,
                        selected ? TrsSkin.WHITE : TrsSkin.BLACK);
            }
        }
    }

    private List<PowerAction> powerChoices() {
        return session.user.isEmpty() ? List.of(PowerAction.SHUT_DOWN, PowerAction.RESTART)
                : List.of(PowerAction.SHUT_DOWN, PowerAction.RESTART, PowerAction.LOG_OFF);
    }

    private void showShutdown() {
        confirmingShutdown = true;
        powerAction = PowerAction.SHUT_DOWN;
        powerListOpen = false;
        powerHelp = false;
    }

    private void confirmPowerAction() {
        confirmingShutdown = false;
        powerListOpen = false;
        clearPasswords();
        startupTicks = 0;
        shutdownStatusTicks = powerAction == PowerAction.LOG_OFF
                ? LOG_OFF_TICKS : session.settings.bootMode().shutdownTicks - POWER_OFF_TICKS;
        page = Page.SHUTTING_DOWN;
        if (powerAction != PowerAction.LOG_OFF) KuaYueOsSound.LOGOUT.play();
    }

    private void frame(GuiGraphics g, int x, int y, int w, int h, String title) {
        TrsSkin.rect(g, x, y, w, h, TrsSkin.SILVER);
        TrsSkin.raised(g, x, y, w, h);
        TrsSkin.titleBar(g, x + 2, y + 2, w - 4, 16, true);
        TrsSkin.textIn(g, font, title, x + 8, y + 2, 16, TrsSkin.WHITE);
    }

    private void paintBrandBanner(GuiGraphics g, int x, int y, int width, int height) {
        TrsSkin.rect(g, x, y, width, height, TrsSkin.WHITE);
        int badgeHeight = height - 8;
        int badgeWidth = Math.round(badgeHeight * 550f / 534);
        g.blit(BOOT_ART, x + 8, y + 4, badgeWidth, badgeHeight,
                493, 56, 550, 534, 1536, 1024);

        int titleX = x + 16 + badgeWidth;
        int wordmarkWidth = 35;
        int wordmarkX = x + width - wordmarkWidth - 6;
        int titleWidth = Math.min(wordmarkX - titleX - 8, (height - 10) * 6);
        int titleHeight = Math.round(titleWidth / 6f);
        g.blit(BOOT_ART, titleX, y + (height - titleHeight) / 2,
                titleWidth, titleHeight, 170, 637, 1200, 200, 1536, 1024);
        paintWordmark(g, wordmarkX, y + 4, wordmarkWidth);
    }

    private void paintWordmark(GuiGraphics g, int x, int y, int width) {
        g.blit(WORDMARK, x, y, width, Math.round(width * 223f / 814),
                0, 0, 814, 223, 814, 223);
    }

    private void button(GuiGraphics g, String caption, int x, int y, int w, int h, boolean primary) {
        TrsSkin.button(g, font, caption, x, y, w, h, true, pressed(x, y, w, h));
        if (primary) TrsSkin.focusDots(g, x + 3, y + 3, w - 6, h - 6, TrsSkin.SILVER_DARK);
    }

    private boolean pressed(int x, int y, int w, int h) {
        return mouseDown && within(pointerX, pointerY, x, y, w, h);
    }

    private boolean within(float px, float py, int x, int y, int w, int h) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }

    boolean hasOverlay() {
        return shellDialog != null || startOpen || desktopMenu != null;
    }

    void capture(CompoundTag tag) {
        tag.putBoolean("Start", startOpen);
        tag.putBoolean("Programs", programsOpen);
        tag.putBoolean("Create", page == Page.CREATE);
        if (page != Page.DESKTOP) return;
        var shell = new CompoundTag();
        if (programsOpen) {
            shell.putInt("programOffset", programOffset);
            shell.putInt("folder", folderIndex);
            shell.putInt("folderOffset", folderOffset);
        }
        if (shellDialog == ShellDialog.RUN || shellDialog == ShellDialog.CALENDAR
                || shellDialog == ShellDialog.VERSION || shellDialog == ShellDialog.SYSTEM_PROPERTIES) {
            shell.putString("dialog", shellDialog.name());
            shell.putString("return", session.mountOf(shellReturn));
            if (shellDialog == ShellDialog.RUN) runInput.presentation(shell, "run", false);
            if (shellDialog == ShellDialog.CALENDAR) calendar.presentation(shell, false);
        }
        tag.put("Shell", shell);
    }

    void follow(CompoundTag tag) {
        startOpen = tag.getBoolean("Start");
        programsOpen = tag.getBoolean("Programs");
        if (page == Page.DESKTOP && tag.contains("Shell")) {
            var shell = tag.getCompound("Shell");
            programOffset = Math.clamp(shell.getInt("programOffset"), 0,
                    Math.max(0, programEntries.size() - visibleProgramRows()));
            int folder = shell.contains("folder") ? shell.getInt("folder") : -1;
            if (programsOpen && folder >= 0 && folder < programEntries.size() && programEntries.get(folder).isFolder()) {
                openFolder(folder);
                folderOffset = Math.clamp(shell.getInt("folderOffset"), 0,
                        Math.max(0, folderPrograms().size() - visibleRows(folderPrograms().size())));
            } else closeFolder();
            if (shellDialog != ShellDialog.PERSONALIZATION && shellDialog != ShellDialog.EMPTY_RECYCLE) {
                shellDialog = switch (shell.getString("dialog")) {
                    case "RUN" -> ShellDialog.RUN;
                    case "CALENDAR" -> ShellDialog.CALENDAR;
                    case "VERSION" -> ShellDialog.VERSION;
                    case "SYSTEM_PROPERTIES" -> ShellDialog.SYSTEM_PROPERTIES;
                    default -> null;
                };
                shellReturn = session.windowAt(shell.getString("return"));
                if (shellDialog == ShellDialog.RUN) runInput.presentation(shell, "run", true);
                if (shellDialog == ShellDialog.CALENDAR) calendar.presentation(shell, true);
            }
        }
        if ((page == Page.CREATE || page == Page.LOGIN) && (page == Page.CREATE) != tag.getBoolean("Create")) {
            clearPasswords();
            page = tag.getBoolean("Create") ? Page.CREATE : Page.LOGIN;
        }
    }

    private void prepareLogon() {
        List<String> names = session.users();
        page = names.isEmpty() && session.accountError.isEmpty() ? Page.CREATE : Page.LOGIN;
        username = names.isEmpty() ? "" : names.getFirst();
        clearPasswords();
        field = username.isEmpty() ? 0 : 1;
    }

    private void toggleCreate() {
        if (page == Page.CREATE) {
            prepareLogon();
            page = Page.LOGIN;
        } else {
            page = Page.CREATE;
            username = "";
            field = 0;
            clearPasswords();
        }
        message = "";
    }

    private void clearPasswords() {
        password.setLength(0);
        repeatedPassword.setLength(0);
    }

    private void cycleUser(int step) {
        var names = session.users();
        if (names.isEmpty()) return;
        int index = names.indexOf(username);
        username = names.get(index < 0 ? 0 : Math.floorMod(index + step, names.size()));
        password.setLength(0);
        field = 1;
        message = "";
    }

    private void submit() {
        String name = username.strip();
        boolean create = page == Page.CREATE;
        if (name.isEmpty() || password.isEmpty()) {
            message = "请输入用户名和密码。";
            KuaYueOsSound.CHORD.play();
            return;
        }
        if (create && CharSequence.compare(password, repeatedPassword) != 0) {
            message = "两次输入的密码不一致。";
            KuaYueOsSound.CHORD.play();
            return;
        }
        char[] secret = new char[password.length()];
        password.getChars(0, password.length(), secret, 0);
        message = session.signIn(name, secret, create);
        clearPasswords();
        if (message.isEmpty()) {
            startupTicks = 0;
            page = Page.SIGNING_IN;
        } else {
            field = 1;
            KuaYueOsSound.CHORD.play();
        }
    }

    private void selectStartItem(int index) {
        var item = startItems.get(index);
        if (item == StartItem.PROGRAMS) {
            menuIndex = 0;
            programsOpen = true;
            return;
        }
        startOpen = false;
        programsOpen = false;
        if (item.program != null) {
            session.open(item.program);
            return;
        }
        switch (item) {
            case DOCUMENTS -> session.openUtility(KuaYueOsSession.FILE_MANAGER, KuaYueFiles.DOCUMENTS);
            case RUN -> showRun(null);
            case LOG_OFF -> session.logOff();
            case SHUT_DOWN -> showShutdown();
            default -> { }
        }
    }

    void toggleStartMenu() {
        desktopMenu = null;
        startOpen = !startOpen;
        programsOpen = false;
        menuIndex = -1;
        programIndex = -1;
        programOffset = 0;
        closeFolder();
    }

    void showRun(Screen returnTo) {
        if (startOpen) toggleStartMenu();
        desktopMenu = null;
        if (returnTo != null) shellReturn = returnTo;
        session.clearShortcutClick();
        shellDialog = ShellDialog.RUN;
        runInput.selectAll();
        runError = "";
    }

    void showCalendar(Screen returnTo) {
        if (startOpen) toggleStartMenu();
        shellReturn = returnTo;
        shellDialog = ShellDialog.CALENDAR;
        calendar.open();
    }

    private void closeShellDialog() {
        if (shellDialog == ShellDialog.PERSONALIZATION) personalization.close();
        shellDialog = null;
        shellButtonPress = null;
        draggingAbout = false;
        if (shellReturn != null) {
            var previous = shellReturn;
            shellReturn = null;
            session.showScreen(previous);
        }
    }

    @Override
    public void removed() {
        if (shellDialog == ShellDialog.PERSONALIZATION) {
            personalization.close();
            shellDialog = null;
            shellButtonPress = null;
        }
        super.removed();
    }

    private void executeRun() {
        String name = runInput.value().strip();
        if (name.isEmpty()) return;
        if (name.equalsIgnoreCase("kver")) {
            shellDialog = ShellDialog.VERSION;
            return;
        }
        var program = session.findProgram(name);
        if (program == null) {
            runError = "找不到程序：" + name;
            KuaYueOsSound.CHORD.play();
            runInput.selectAll();
            return;
        }
        shellDialog = null;
        shellReturn = null;
        session.open(program);
    }

    private static final int RUN_X = 3;
    private static final int RUN_HEIGHT = 125;

    private int runY() { return taskbarY() - RUN_HEIGHT - 3; }

    private void paintShellDialog(GuiGraphics g) {
        if (shellDialog == ShellDialog.RUN) {
            var pose = g.pose();
            pose.pushPose();
            pose.translate(RUN_X, runY(), 0);
            frame(g, 0, 0, 324, RUN_HEIGHT, "运行");
            TrsSkin.closeButton(g, 308, 4, 12, 11, shellPressed(RUN_X + 308, runY() + 4));
            KuaYueDesktop.paintIcon(g, 13, 29, 21, "run");
            TrsSkin.text(g, font, "输入程序名称。", 43, 35, TrsSkin.BLACK);
            TrsSkin.textIn(g, font, "打开", 13, 58, 19, TrsSkin.BLACK);
            runInput.paint(g, font, 43, 58, 263, 19, true);
            TrsSkin.text(g, font, font.plainSubstrByWidth(runError, 168), 13, 94, TrsSkin.RED);
            TrsSkin.button(g, font, "确定", 184, 90, 61, 19, true, shellPressed(RUN_X + 184, runY() + 90));
            TrsSkin.button(g, font, "取消", 251, 90, 59, 19, true, shellPressed(RUN_X + 251, runY() + 90));
            pose.popPose();
        } else if (shellDialog == ShellDialog.PERSONALIZATION) {
            personalization.paint(g, font, this::shellPressed);
        } else if (shellDialog == ShellDialog.CALENDAR) {
            calendar.paint(g, font, mouseDown ? shellButtonPress : null, pointerX, pointerY);
        } else if (shellDialog == ShellDialog.SYSTEM_PROPERTIES) {
            paintSystemProperties(g);
        } else if (shellDialog == ShellDialog.EMPTY_RECYCLE) {
            frame(g, RECYCLE_PROMPT_X, RECYCLE_PROMPT_Y, RECYCLE_PROMPT_WIDTH, RECYCLE_PROMPT_HEIGHT, "清空回收站");
            TrsSkin.textCentered(g, font, "永久删除回收站内的所有文件？", W / 2f,
                    RECYCLE_PROMPT_Y + 40, TrsSkin.BLACK);
            TrsSkin.button(g, font, "确定", RECYCLE_CONFIRM_X, RECYCLE_BUTTON_Y, 70, 19, true,
                    shellPressed(RECYCLE_CONFIRM_X, RECYCLE_BUTTON_Y));
            TrsSkin.button(g, font, "取消", RECYCLE_CANCEL_X, RECYCLE_BUTTON_Y, 70, 19, true,
                    shellPressed(RECYCLE_CANCEL_X, RECYCLE_BUTTON_Y));
        } else {
            frame(g, aboutX, aboutY, ABOUT_WIDTH, ABOUT_HEIGHT, "关于 KuaYueOS2000");
            TrsSkin.closeButton(g, aboutX + 290, aboutY + 4, 12, 11, shellPressed(aboutX + 290, aboutY + 4));
            paintBrandBanner(g, aboutX + 3, aboutY + 19, 300, 53);
            TrsSkin.text(g, font, "KuaYueOS2000 Professional", aboutX + 16, aboutY + 88, TrsSkin.BLACK);
            TrsSkin.text(g, font, "版本 5.0.0000", aboutX + 16, aboutY + 108, TrsSkin.BLACK);
            TrsSkin.text(g, font, "KuaYue Team (C) 2026", aboutX + 16, aboutY + 127, TrsSkin.SILVER_DARKER);
            TrsSkin.button(g, font, "确定", aboutX + 224, aboutY + 152, 66, 19, true,
                    shellPressed(aboutX + 224, aboutY + 152));
        }
    }

    private void openPersonalization() {
        shellDialog = ShellDialog.PERSONALIZATION;
        personalization.open();
    }

    private static String createRegistrationNumber() {
        var random = ThreadLocalRandom.current();
        return String.format(Locale.ROOT, "%05d-%03d-%07d-%05d", random.nextInt(100_000),
                random.nextInt(1_000), random.nextInt(10_000_000), random.nextInt(100_000));
    }

    private void paintSystemProperties(GuiGraphics g) {
        frame(g, 87, 83, 306, 187, "系统特性");
        TrsSkin.closeButton(g, 377, 87, 12, 11, shellPressed(377, 87));
        KuaYueDesktop.paintIcon(g, 99, 104, 32, "computer");
        TrsSkin.text(g, font, "系统:", 142, 108, TrsSkin.BLACK);
        TrsSkin.text(g, font, "KuaYueOS2000 Professional", 154, 120, TrsSkin.BLACK);
        TrsSkin.text(g, font, "5.00.0000", 154, 132, TrsSkin.BLACK);
        TrsSkin.text(g, font, "注册到:", 142, 147, TrsSkin.BLACK);
        TrsSkin.text(g, font, font.plainSubstrByWidth(session.user, 198), 154, 159, TrsSkin.BLACK);
        TrsSkin.text(g, font, registrationNumber, 154, 171, TrsSkin.BLACK);
        TrsSkin.text(g, font, "计算机:", 142, 186, TrsSkin.BLACK);
        TrsSkin.text(g, font, "KuaYue Station PC · KY-586", 154, 198, TrsSkin.BLACK);
        TrsSkin.text(g, font, "AT/AT COMPATIBLE", 154, 210, TrsSkin.BLACK);
        TrsSkin.text(g, font, String.format(Locale.ROOT, "%,d KB RAM", MEMORY_KB), 154, 222, TrsSkin.BLACK);
        TrsSkin.button(g, font, "确定", 171, 240, 66, 19, true, shellPressed(171, 240));
        TrsSkin.button(g, font, "取消", 243, 240, 66, 19, true, shellPressed(243, 240));
        TrsSkin.raised(g, 315, 240, 66, 19);
        TrsSkin.textInCentered(g, font, "应用", 348, 240, 19, TrsSkin.SILVER_DARKER);
    }

    private boolean shellPressed(int x, int y) {
        return shellButtonPress != null && mouseDown && shellButtonPress.drawsPressed(x, y, pointerX, pointerY);
    }

    private boolean pressShellButton(float pointerX, float pointerY, int x, int y, int w, int h, Runnable action) {
        if (!within(pointerX, pointerY, x, y, w, h)) return false;
        shellButtonPress = new TrsSkin.ButtonPress(x, y, w, h, action);
        return true;
    }

    private void emptyRecycleFromDesktop() {
        closeShellDialog();
        fileAction(session::emptyRecycle);
    }

    private void clickShellDialog(float x, float y) {
        switch (shellDialog) {
            case RUN -> {
                int top = runY();
                if (pressShellButton(x, y, RUN_X + 308, top + 4, 12, 11, this::closeShellDialog)
                        || pressShellButton(x, y, RUN_X + 251, top + 90, 59, 19, this::closeShellDialog)
                        || pressShellButton(x, y, RUN_X + 184, top + 90, 61, 19, this::executeRun)) return;
                if (within(x, y, RUN_X + 43, top + 58, 263, 19)) runInput.click(font, x - RUN_X - 47, 255);
            }
            case PERSONALIZATION -> shellButtonPress = personalization.click(x, y, this::closeShellDialog);
            case CALENDAR -> shellButtonPress = calendar.click(x, y, this::closeShellDialog);
            case EMPTY_RECYCLE -> {
                if (pressShellButton(x, y, RECYCLE_CONFIRM_X, RECYCLE_BUTTON_Y, 70, 19, this::emptyRecycleFromDesktop)) return;
                pressShellButton(x, y, RECYCLE_CANCEL_X, RECYCLE_BUTTON_Y, 70, 19, this::closeShellDialog);
            }
            case SYSTEM_PROPERTIES -> {
                if (pressShellButton(x, y, 377, 87, 12, 11, this::closeShellDialog)) return;
                if (pressShellButton(x, y, 171, 240, 66, 19, this::closeShellDialog)) return;
                pressShellButton(x, y, 243, 240, 66, 19, this::closeShellDialog);
            }
            case VERSION -> {
                if (pressShellButton(x, y, aboutX + 290, aboutY + 4, 12, 11, this::closeShellDialog)
                        || pressShellButton(x, y, aboutX + 224, aboutY + 152, 66, 19, this::closeShellDialog)) return;
                if (within(x, y, aboutX + 3, aboutY + 3, ABOUT_WIDTH - 6, 16)) {
                    draggingAbout = true;
                    aboutGrabX = x - aboutX;
                    aboutGrabY = y - aboutY;
                }
            }
        }
    }

    void showDesktopMenu(KuaYueDesktop.Viewport viewport, double x, double y) {
        desktopMenuX = (float) ((x - viewport.x()) / viewport.scale());
        desktopMenuY = (float) ((y - viewport.y()) / viewport.scale());
        requestedMenuSlot = KuaYueDesktop.shortcutHit(viewport, x, y);
        if (font == null) desktopMenuRequested = true;
        else createDesktopMenu(requestedMenuSlot);
    }

    private void createDesktopMenu(int slot) {
        if (startOpen) toggleStartMenu();
        session.clearShortcutClick();
        desktopNotice = "";
        var file = slot < 0 ? null : session.desktopFile(slot);
        var program = slot < 0 ? null : session.shortcutAt(slot);
        if (!session.isSelectedDesktopItem(program, file)) session.selectDesktopItem(program, file);
        if (session.desktopSelectionSize() > 1) {
            boolean hasFiles = session.hasSelectedDesktopFiles();
            showMenu(List.of(menu("复制文件", hasFiles ? () -> session.copyDesktopSelection(false) : null),
                    menu("剪切文件", hasFiles ? () -> session.copyDesktopSelection(true) : null),
                    menu("删除", () -> fileAction(session::recycleDesktopSelection))));
        } else if (file != null) {
            showMenu(List.of(menu("打开", () -> session.openFile(file)),
                    menu("复制", () -> session.copyDesktopSelection(false)),
                    menu("剪切", () -> session.copyDesktopSelection(true)),
                    menu("重命名", () -> startDesktopRename(file)),
                    menu("删除", () -> fileAction(session::recycleDesktopSelection)),
                    menu("属性", () -> showFileProperties(file))));
        } else if (KuaYueOsSession.RECYCLE.equals(program)) {
            showMenu(List.of(menu("打开", () -> session.openUtility(KuaYueOsSession.RECYCLE, KuaYueFiles.RECYCLE)),
                    menu("清空回收站", session.files.children(KuaYueFiles.RECYCLE).isEmpty()
                            ? null : () -> shellDialog = ShellDialog.EMPTY_RECYCLE),
                    menu("属性", () -> showProgramProperties(program))));
        } else if (KuaYueOsSession.COMPUTER.equals(program)) {
            showMenu(List.of(menu("打开", () -> session.open(program)),
                    menu("属性", () -> shellDialog = ShellDialog.SYSTEM_PROPERTIES)));
        } else if (program != null) {
            showMenu(List.of(menu("打开", () -> session.open(program)),
                    menu("删除", KuaYueOsSession.removableShortcut(program)
                            ? () -> fileAction(session::recycleDesktopSelection) : null),
                    menu("属性", () -> showProgramProperties(program))));
        } else {
            showMenu(List.of(menu("刷新", () -> fileAction(() -> session.files.reload())),
                    menu("新建  ►", this::showNewMenu),
                    menu("粘贴", session.files.canPaste(KuaYueFiles.DESKTOP)
                            ? () -> fileAction(session::pasteDesktopFiles) : null),
                    menu("个性化", session.settings.enabled(KuaYueOsSettings.Feature.WALLPAPER) ? this::openPersonalization : null),
                    menu("属性", () -> showMenu(List.of(menu("KuaYueOS2000 Professional", null),
                            menu("桌面分辨率：480 × 360", null), menu("当前用户：" + session.user, null),
                            menu("确定", () -> desktopMenu = null))))));
        }
    }

    private void showProgramProperties(KuaYueOsSession.Program program) {
        showMenu(List.of(menu(program.title(), null),
                menu("类型：程序快捷方式", null), menu("确定", () -> desktopMenu = null)));
    }

    private void startDesktopRename(KuaYueFiles.Entry file) {
        if (file != null) {
            session.clearShortcutClick();
            desktopRename = new KuaYueFileRename(file);
        }
    }

    private int renameX(int slot) {
        return Math.clamp(KuaYueDesktop.shortcutCenterX(slot) - DESKTOP_RENAME_WIDTH / 2,
                2, W - DESKTOP_RENAME_WIDTH - 2);
    }

    private int renameY(int slot) {
        return Math.min(KuaYueDesktop.shortcutLabelY(slot) - 2, taskbarY() - 17);
    }

    private void paintDesktopRename(GuiGraphics g) {
        if (desktopRename == null) return;
        int slot = session.desktopSlot(desktopRename.id());
        if (slot < 0) return;
        desktopRename.paint(g, font, renameX(slot), renameY(slot), DESKTOP_RENAME_WIDTH, 15, true);
    }

    private boolean commitDesktopRename() {
        if (!desktopRename.commit(session.files)) {
            desktopNotice = desktopRename.error;
            return false;
        }
        desktopRename = null;
        desktopNotice = "";
        session.updateDesktopFiles();
        return true;
    }

    private void showNewMenu() {
        showMenu(KuaYueFiles.CREATABLE_KINDS.stream()
                .map(kind -> menu(kind.label, () -> fileAction(() -> session.files.createDefault(KuaYueFiles.DESKTOP, kind))))
                .toList());
    }

    private void showFileProperties(KuaYueFiles.Entry file) {
        showMenu(List.of(menu(file.name(), null), menu("类型：" + file.kind().label, null),
                menu("位置：" + session.files.location(file.parent()), null),
                menu("确定", () -> desktopMenu = null)));
    }

    private KuaYueContextMenu.Item menu(String label, Runnable action) {
        return new KuaYueContextMenu.Item(label, action);
    }

    private void showMenu(List<KuaYueContextMenu.Item> items) {
        desktopMenu = new KuaYueContextMenu(font, desktopMenuX, desktopMenuY, taskbarY(), items);
    }

    @FunctionalInterface
    private interface FileAction { void run() throws java.io.IOException; }

    private void fileAction(FileAction action) {
        try {
            action.run();
            session.updateDesktopFiles();
        } catch (java.io.IOException | IllegalArgumentException e) {
            desktopNotice = e.getMessage();
            KuaYueOsSound.CHORD.play();
        }
    }

    private void closeFolder() {
        folderIndex = -1;
        folderProgramIndex = -1;
        folderOffset = 0;
    }

    private void openFolder(int index) {
        if (folderIndex == index) return;
        closeFolder();
        folderIndex = index;
    }

    private void selectProgramEntry(int index) {
        var entry = programEntries.get(index);
        if (entry.isFolder()) openFolder(index);
        else session.open(entry.program());
    }

    private KuaYueOsSession.Program startProgram(int leaf, int child, int main) {
        if (leaf >= 0) return folderPrograms().get(leaf);
        if (child >= 0) return programEntries.get(child).program();
        return main >= 0 ? startItems.get(main).program : null;
    }

    private void clearStartShortcutPress() {
        startShortcutPress = null;
        draggingStartShortcut = false;
    }

    private void updateStartShortcutDrag(double x, double y) {
        if (!draggingStartShortcut && Math.hypot(x - startShortcutPress.x(), y - startShortcutPress.y()) >= 4 * scale) {
            draggingStartShortcut = true;
            toggleStartMenu();
        }
    }

    private int folderMenuRow(float x, float y) {
        if (folderIndex < 0) return -1;
        int top = folderMenuY() + 2;
        return within(x, y, folderMenuX() + 2, top, SUBMENU_W - 4, visibleRows(folderPrograms().size()) * MENU_ROW)
                ? (int) (y - top) / MENU_ROW + folderOffset : -1;
    }

    private int menuRow(float x, float y, boolean child) {
        int left = child ? programsMenuX() + 2 : startMenuX() + MENU_SIDEBAR;
        int width = child ? SUBMENU_W - 4 : MENU_W - MENU_SIDEBAR - 2;
        int rows = child ? visibleProgramRows() : startItems.size();
        int top = (child ? programsMenuY() : startMenuY()) + 2;
        return within(x, y, left, top, width, rows * MENU_ROW) ? (int) (y - top) / MENU_ROW + (child ? programOffset : 0) : -1;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (shellDialog != null) {
            if (button == 0 && draggingAbout) {
                aboutX = Math.clamp(Math.round((float) ((mouseX - originX) / scale) - aboutGrabX), 0, W - ABOUT_WIDTH);
                aboutY = Math.clamp(Math.round((float) ((mouseY - originY) / scale) - aboutGrabY), 0, taskbarY() - ABOUT_HEIGHT);
            }
            return true;
        }
        if (button == 0 && startShortcutPress != null) {
            updateStartShortcutDrag(mouseX, mouseY);
            return true;
        }
        return session.dragShortcut(KuaYueDesktop.viewport(width, height), mouseX, mouseY, button)
                || super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (shellDialog != null) {
            if (button == 0) {
                draggingAbout = false;
                var press = shellButtonPress;
                shellButtonPress = null;
                float x = (float) ((mouseX - originX) / scale);
                float y = (float) ((mouseY - originY) / scale);
                if (press != null && press.contains(x, y)) press.action().run();
            }
            return true;
        }
        if (button == 0 && startShortcutPress != null) {
            updateStartShortcutDrag(mouseX, mouseY);
            var program = startShortcutPress.program();
            if (draggingStartShortcut) {
                int slot = session.startShortcutDropSlot(KuaYueDesktop.viewport(width, height), mouseX, mouseY, program);
                clearStartShortcutPress();
                if (slot >= 0) fileAction(() -> {
                    session.placeDesktopShortcut(program, slot);
                    session.selectDesktopItem(program, null);
                });
            } else {
                clearStartShortcutPress();
                float x = (float) ((mouseX - originX) / scale);
                float y = (float) ((mouseY - originY) / scale);
                if (startOpen && program.equals(startProgram(folderMenuRow(x, y),
                        programsOpen ? menuRow(x, y, true) : -1, menuRow(x, y, false)))) session.open(program);
            }
            return true;
        }
        return session.releaseShortcut(KuaYueDesktop.viewport(width, height), mouseX, mouseY, button)
                || super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (startShortcutPress != null) return true;
        float x = (float) ((mouseX - originX) / scale);
        float y = (float) ((mouseY - originY) / scale);
        if (shellDialog == ShellDialog.PERSONALIZATION) {
            personalization.scroll(x, y, vertical);
            return true;
        }
        if (startOpen && programsOpen && folderMenuRow(x, y) >= 0 && vertical != 0) {
            folderOffset = Math.clamp(folderOffset + (vertical < 0 ? 1 : -1),
                    0, folderPrograms().size() - visibleRows(folderPrograms().size()));
            folderProgramIndex = folderMenuRow(x, y);
            return true;
        }
        if (startOpen && programsOpen && menuRow(x, y, true) >= 0 && vertical != 0) {
            closeFolder();
            programOffset = Math.clamp(programOffset + (vertical < 0 ? 1 : -1),
                    0, programEntries.size() - visibleProgramRows());
            programIndex = menuRow(x, y, true);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (startShortcutPress != null) return true;
        float x = (float) ((mouseX - originX) / scale);
        float y = (float) ((mouseY - originY) / scale);
        if (shellDialog != null) {
            if ((button == 0 || button == 1) && shellButtonPress == null && !draggingAbout) {
                boolean onDialog = switch (shellDialog) {
                    case RUN -> within(x, y, RUN_X, runY(), 324, RUN_HEIGHT);
                    case PERSONALIZATION -> personalization.contains(x, y);
                    case CALENDAR -> calendar.contains(x, y);
                    case SYSTEM_PROPERTIES -> within(x, y, 87, 83, 306, 187);
                    case VERSION -> within(x, y, aboutX, aboutY, ABOUT_WIDTH, ABOUT_HEIGHT);
                    case EMPTY_RECYCLE -> within(x, y, RECYCLE_PROMPT_X, RECYCLE_PROMPT_Y,
                            RECYCLE_PROMPT_WIDTH, RECYCLE_PROMPT_HEIGHT);
                };
                if (onDialog && button == 0) clickShellDialog(x, y);
                else if (!onDialog && within(x, y, 0, 0, W, H)) {
                    if (shellDialog == ShellDialog.CALENDAR || shellDialog == ShellDialog.RUN && button == 0
                            && session.isDesktopBlank(KuaYueDesktop.viewport(width, height), mouseX, mouseY)) closeShellDialog();
                    else KuaYueOsSound.DING.play();
                }
            }
            return true;
        }
        if (desktopRename != null && (button == 0 || button == 1)) {
            int slot = session.desktopSlot(desktopRename.id());
            if (slot >= 0 && within(x, y, renameX(slot), renameY(slot), DESKTOP_RENAME_WIDTH, 15)) {
                if (button == 0) desktopRename.field.click(font, x - renameX(slot) - 4, DESKTOP_RENAME_WIDTH - 8);
                return true;
            }
            if (!commitDesktopRename()) return true;
        }
        if (page == Page.DESKTOP && button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && !confirmingShutdown) {
            session.desktopRightClick(KuaYueDesktop.viewport(width, height), mouseX, mouseY);
            return true;
        }
        if (button != 0 || isTransition()) {
            session.clearShortcutClick();
            return true;
        }
        if (confirmingShutdown) {
            if (within(x, y, POWER_X, POWER_Y, POWER_W, 167)) clickShutdown(x, y);
            else if (within(x, y, 0, 0, W, H)) KuaYueOsSound.DING.play();
            return true;
        }
        if (page == Page.DESKTOP) {
            if (desktopMenu != null) {
                var action = desktopMenu.action(x, y);
                desktopMenu = null;
                if (action != null) action.run();
                return true;
            }
            desktopNotice = "";
            if (startOpen || y >= taskbarY()) session.clearShortcutClick();
            boolean menuWasOpen = startOpen;
            if (KuaYueTaskbar.click(session, x - desktopLeft(), y - taskbarY(), this::toggleStartMenu)) {
                if (menuWasOpen && startOpen) toggleStartMenu();
            } else if (startOpen) {
                int leaf = folderMenuRow(x, y);
                int child = programsOpen ? menuRow(x, y, true) : -1;
                int main = menuRow(x, y, false);
                var program = startProgram(leaf, child, main);
                if (program != null) startShortcutPress = new StartShortcutPress(program, mouseX, mouseY);
                else if (child >= 0) selectProgramEntry(child);
                else if (main >= 0) selectStartItem(main);
                else if (!within(x, y, startMenuX(), startMenuY(), MENU_W, taskbarY() - startMenuY())
                        && (!programsOpen || !within(x, y, programsMenuX(), programsMenuY(),
                        SUBMENU_W, visibleProgramRows() * MENU_ROW + 4))
                        && (folderIndex < 0 || !within(x, y, folderMenuX(), folderMenuY(), SUBMENU_W,
                                visibleRows(folderPrograms().size()) * MENU_ROW + 4))) toggleStartMenu();
            } else {
                session.clickDesktop(KuaYueDesktop.viewport(width, height), mouseX, mouseY);
            }
        } else {
            int fields = page == Page.CREATE ? 3 : 2;
            for (int index = 0; index < fields; index++) {
                if (within(x, y, FIELD_X, FIELD_Y + index * FIELD_STEP, FIELD_W, 18)) field = index;
            }
            if (page == Page.LOGIN && session.users().size() > 1 && within(x, y, 121, 204, 64, 17)) cycleUser(1);
            if (within(x, y, 121, 251, 75, 18)) submit();
            else if (within(x, y, 203, 251, 75, 18)) toggleCreate();
            else if (within(x, y, 285, 251, 70, 18)) showShutdown();
        }
        return true;
    }

    private void clickShutdown(float x, float y) {
        if (powerListOpen) {
            var choices = powerChoices();
            int listY = POWER_FIELD_Y + POWER_FIELD_H;
            if (within(x, y, POWER_FIELD_X, listY, POWER_FIELD_W, choices.size() * POWER_FIELD_H)) {
                powerAction = choices.get((int) (y - listY) / POWER_FIELD_H);
            }
            powerListOpen = false;
            return;
        }
        if (within(x, y, POWER_FIELD_X, POWER_FIELD_Y, POWER_FIELD_W, POWER_FIELD_H)) powerListOpen = true;
        else if (within(x, y, 170, POWER_BUTTON_Y, 66, 18)) confirmPowerAction();
        else if (within(x, y, 241, POWER_BUTTON_Y, 66, 18)
                || within(x, y, POWER_X + POWER_W - 16, POWER_Y + 4, 12, 11)) confirmingShutdown = false;
        else if (within(x, y, 312, POWER_BUTTON_Y, 66, 18)) powerHelp = !powerHelp;
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        if (desktopMenu != null) desktopMenu.hover((float) ((mouseX - originX) / scale), (float) ((mouseY - originY) / scale));
        if (!startOpen || startShortcutPress != null) return;
        float x = (float) ((mouseX - originX) / scale);
        float y = (float) ((mouseY - originY) / scale);
        int main = menuRow(x, y, false);
        int leaf = folderMenuRow(x, y);
        if (leaf >= 0) {
            folderProgramIndex = leaf;
            return;
        }
        int child = programsOpen ? menuRow(x, y, true) : -1;
        if (child >= 0) {
            programIndex = child;
            folderProgramIndex = -1;
            if (programEntries.get(child).isFolder()) openFolder(child);
            else closeFolder();
        } else if (main >= 0) {
            menuIndex = main;
            programsOpen = main == 0;
            if (!programsOpen) closeFolder();
        }
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (startShortcutPress != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) clearStartShortcutPress();
            return true;
        }
        if (desktopRename != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                desktopRename = null;
                desktopNotice = "";
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                commitDesktopRename();
            } else if (desktopRename.field.keyPressed(minecraft, key, modifiers)) desktopNotice = "";
            return true;
        }
        if (shellDialog != null) {
            boolean enter = key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
            shellButtonPress = null;
            if (key == GLFW.GLFW_KEY_ESCAPE) closeShellDialog();
            else if (enter && shellDialog == ShellDialog.EMPTY_RECYCLE) emptyRecycleFromDesktop();
            else if (enter && shellDialog == ShellDialog.PERSONALIZATION) {
                if (personalization.apply()) closeShellDialog();
            } else if (enter && shellDialog != ShellDialog.RUN) closeShellDialog();
            else if (shellDialog == ShellDialog.RUN) {
                if (enter) executeRun();
                else if (runInput.keyPressed(minecraft, key, modifiers)) runError = "";
            }
            return true;
        }
        boolean enter = key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
        if (confirmingShutdown) {
            if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
                var choices = powerChoices();
                int step = key == GLFW.GLFW_KEY_UP ? -1 : 1;
                powerAction = choices.get(Math.floorMod(choices.indexOf(powerAction) + step, choices.size()));
            } else if (key == GLFW.GLFW_KEY_SPACE) powerListOpen = !powerListOpen;
            else if (key == GLFW.GLFW_KEY_F1 || key == GLFW.GLFW_KEY_H) powerHelp = !powerHelp;
            else if (enter || key == GLFW.GLFW_KEY_Y) {
                if (powerListOpen) powerListOpen = false;
                else confirmPowerAction();
            } else if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_N) {
                if (powerListOpen) powerListOpen = false;
                else confirmingShutdown = false;
            }
            return true;
        }
        if (isTransition()) return true;
        if (page == Page.DESKTOP) {
            if (session.runShortcut(key, modifiers)) return true;
            if (!startOpen && desktopMenu == null) {
                if (key == GLFW.GLFW_KEY_F2 && session.selectedDesktopFile() != null) {
                    startDesktopRename(session.selectedDesktopFile());
                    return true;
                }
                try {
                    if (session.desktopClipboard(key)) return true;
                } catch (java.io.IOException | IllegalArgumentException e) {
                    desktopNotice = e.getMessage();
                    KuaYueOsSound.CHORD.play();
                    return true;
                }
            }
            if (desktopMenu != null && key == GLFW.GLFW_KEY_ESCAPE) {
                desktopMenu = null;
                return true;
            }
            if (key == GLFW.GLFW_KEY_LEFT_SUPER || key == GLFW.GLFW_KEY_RIGHT_SUPER
                    || (key == GLFW.GLFW_KEY_ESCAPE && (modifiers & GLFW.GLFW_MOD_CONTROL) != 0)) {
                toggleStartMenu();
            } else if (startOpen) {
                navigateStartMenu(key, enter);
            } else if (key == GLFW.GLFW_KEY_ESCAPE) showShutdown();
            return true;
        }
        if (enter) submit();
        else if (key == GLFW.GLFW_KEY_TAB) {
            int step = (modifiers & GLFW.GLFW_MOD_SHIFT) == 0 ? 1 : -1;
            field = Math.floorMod(field + step, page == Page.CREATE ? 3 : 2);
        } else if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (page == Page.CREATE && !session.users().isEmpty()) toggleCreate();
            else showShutdown();
        } else if (page == Page.LOGIN && (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN)) {
            cycleUser(key == GLFW.GLFW_KEY_UP ? -1 : 1);
        } else if (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) {
            if (field == 0) username = key == GLFW.GLFW_KEY_DELETE ? "" : removeLast(username);
            else {
                var value = field == 1 ? password : repeatedPassword;
                if (key == GLFW.GLFW_KEY_DELETE) value.setLength(0);
                else if (!value.isEmpty()) value.setLength(value.offsetByCodePoints(value.length(), -1));
            }
        }
        return true;
    }

    private void navigateStartMenu(int key, boolean enter) {
        if (folderIndex >= 0) {
            int count = folderPrograms().size();
            if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_ESCAPE) {
                programIndex = folderIndex;
                closeFolder();
                return;
            }
            folderProgramIndex = navigateMenuRow(key, folderProgramIndex, count);
            folderOffset = menuOffset(folderOffset, folderProgramIndex, count);
            if (enter) session.open(folderPrograms().get(Math.max(0, folderProgramIndex)));
        } else if (programsOpen) {
            int count = programEntries.size();
            programIndex = navigateMenuRow(key, programIndex, count);
            programOffset = menuOffset(programOffset, programIndex, count);
            if (programIndex >= 0 && (enter || (key == GLFW.GLFW_KEY_RIGHT && programEntries.get(programIndex).isFolder()))) {
                selectProgramEntry(programIndex);
            }
            if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_ESCAPE) {
                programsOpen = false;
                programIndex = -1;
            }
        } else {
            if (key == GLFW.GLFW_KEY_UP) menuIndex = menuIndex < 0 ? startItems.size() - 1
                    : Math.floorMod(menuIndex - 1, startItems.size());
            if (key == GLFW.GLFW_KEY_DOWN) menuIndex = (menuIndex + 1) % startItems.size();
            if ((enter && menuIndex >= 0) || (key == GLFW.GLFW_KEY_RIGHT && menuIndex == 0)) selectStartItem(menuIndex);
            if (key == GLFW.GLFW_KEY_ESCAPE) toggleStartMenu();
        }
    }

    private static int navigateMenuRow(int key, int current, int count) {
        if (count == 0) return -1;
        if (key == GLFW.GLFW_KEY_UP) return current < 0 ? count - 1 : Math.floorMod(current - 1, count);
        if (key == GLFW.GLFW_KEY_DOWN) return (current + 1) % count;
        return current;
    }

    private static int menuOffset(int offset, int index, int count) {
        int visible = visibleRows(count);
        return index < 0 ? offset : Math.clamp(offset, Math.max(0, index - visible + 1), Math.min(index, count - visible));
    }

    private String removeLast(String value) {
        return value.isEmpty() ? value : value.substring(0, value.offsetByCodePoints(value.length(), -1));
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        if (desktopRename != null) {
            if (!Character.isISOControl(character) && (modifiers & (GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_CONTROL)) == 0) {
                desktopRename.field.insert(String.valueOf(character));
                desktopNotice = "";
            }
            return true;
        }
        if (shellDialog == ShellDialog.RUN && !Character.isISOControl(character)
                && (modifiers & (GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_CONTROL)) == 0) {
            runInput.insert(String.valueOf(character));
            runError = "";
            return true;
        }
        if (confirmingShutdown || isTransition() || page == Page.DESKTOP
                || Character.isISOControl(character) || (modifiers & (GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_CONTROL)) != 0) {
            return true;
        }
        message = "";
        if (field == 0) {
            if (username.length() < 24) username += character;
        } else {
            var value = field == 1 ? password : repeatedPassword;
            if (value.length() < KuaYueOsAccounts.MAX_PASSWORD_LENGTH) value.append(character);
        }
        return true;
    }

    private boolean isTransition() {
        return page == Page.BOOT || page == Page.LOADING || page == Page.SIGNING_IN
                || page == Page.SHUTTING_DOWN || page == Page.POWER_OFF;
    }
}
