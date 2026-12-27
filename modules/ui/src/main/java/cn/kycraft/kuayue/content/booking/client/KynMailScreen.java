package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.time.RailwayClock;
import cn.kycraft.kuayue.content.booking.OutlinkAddress;

import cn.kycraft.kuayue.content.booking.KynNetwork;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.lwjgl.glfw.GLFW;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

final class KynMailScreen extends Screen implements KuaYueOsSession.Window {
    private static final int RESTORED_WIDTH = 450, RESTORED_HEIGHT = 302;
    static final String TITLE = "KuaYue Outlink Express 5";
    private static final int STARTUP_TICKS = 5 * 20;
    private static final int SPLASH_W = 320, SPLASH_H = 197, SPLASH_BAND = 4;
    private static final int SPLASH_X = (RESTORED_WIDTH - SPLASH_W) / 2, SPLASH_Y = (RESTORED_HEIGHT - SPLASH_H) / 2;
    private static final int LIST_X = 121, LIST_Y = 83, ROW = 14, LIST_ROWS = 6;
    private static final int PREVIEW_Y = 208;
    private static final DateTimeFormatter DATE = RailwayClock.DISPLAY_MINUTE;
    private final KuaYueOsSession os;
    private final KuaYueOsSession.Program program;
    private final KuaYueDesktop.WindowBounds bounds = new KuaYueDesktop.WindowBounds();
    @Override public KuaYueDesktop.WindowBounds windowBounds() { return bounds; }
    private final KuaYueTextField recipient = new KuaYueTextField(OutlinkAddress.MAX_LENGTH);
    private final KuaYueTextField subject = new KuaYueTextField(80);
    private KuaYueDesktop.Viewport viewport;
    private OutlinkBodyEditor body;
    private ListTag inbox = new ListTag(), sent = new ListTag();
    private boolean home = true;
    private int startupTicks;
    private float partialTick;
    private boolean sentFolder, composing, sending, dragging;
    private String selection = "", status = "";
    private int rowOffset, previewOffset, field, refreshTicks;
    private int windowWidth = RESTORED_WIDTH, windowHeight = RESTORED_HEIGHT;
    private double grabX, grabY;

    KynMailScreen(KuaYueOsSession os) {
        super(Component.literal(TITLE));
        this.os = os;
        program = os.program(KuaYueOsSession.MAIL.id());
    }

    @Override protected void init() {
        var next = KuaYueDesktop.viewport(width, height);
        if (!next.equals(viewport)) {
            viewport = next;
            bounds.layout(viewport, 0, 0, RESTORED_WIDTH, RESTORED_HEIGHT);
        }
        if (body == null) resizeEditor();
        request("list", "", "", "");
        refreshTicks = 0;
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { os.close(program); }
    private double x(double worldX) { return (worldX - bounds.x()) / bounds.scaleX(); }
    private double y(double worldY) { return (worldY - bounds.y()) / bounds.scaleY(); }

    @Override public boolean containsWindowPoint(double mx, double my) {
        return bounds.ready() && (starting()
                ? within(x(mx), y(my), SPLASH_X, SPLASH_Y, SPLASH_W, SPLASH_H)
                : within(x(mx), y(my), 0, 0, windowWidth, windowHeight));
    }

    private static boolean within(double x, double y, int left, int top, int w, int h) {
        return x >= left && x < left + w && y >= top && y < top + h;
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        KuaYueDesktop.paintBehindWindow(g, font, width, height, os, program);
        partialTick = delta;
        paintWindow(g, true);
    }

    @Override public void paintWindow(GuiGraphics g, boolean active) {
        if (!bounds.ready()) return;
        viewport.clipWorkArea(g);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(bounds.x(), bounds.y(), 0);
        pose.scale(bounds.scaleX(), bounds.scaleY(), 1);
        if (starting()) {
            paintStartup(g);
            pose.popPose();
            g.disableScissor();
            return;
        }
        TrsSkin.rect(g, 0, 0, windowWidth, windowHeight, TrsSkin.SILVER);
        TrsSkin.raised(g, 0, 0, windowWidth, windowHeight);
        TrsSkin.titleBar(g, 3, 3, windowWidth - 6, 16, active);
        KuaYueDesktop.programIcon(g, 6, 5, program.icon(), 12);
        TrsSkin.textIn(g, font, composing ? "新邮件 - " + TITLE : TITLE, 23, 3, 16, TrsSkin.WHITE);
        KuaYueDesktop.paintWindowButtons(g, font, windowWidth, bounds.maximized());
        TrsSkin.closeButton(g, windowWidth - 17, 6, 12, 11, false);
        if (composing) paintCompose(g, active);
        else paintMailbox(g);
        TrsSkin.sunken(g, 5, windowHeight - 20, windowWidth - 10, 15);
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(status, windowWidth - 20), 10, windowHeight - 20, 15, TrsSkin.BLACK);
        pose.popPose();
        g.disableScissor();
    }

    private void toggleMaximized() {
        bounds.toggleMaximized();
        windowWidth = bounds.maximized() ? KuaYueDesktop.WIDTH : RESTORED_WIDTH;
        windowHeight = bounds.maximized() ? KuaYueDesktop.HEIGHT : RESTORED_HEIGHT;
        resizeEditor();
    }

    private void resizeEditor() {
        String draft = body == null ? "" : body.getValue();
        body = new OutlinkBodyEditor(font, 13, 108, windowWidth - 34, windowHeight - 144);
        body.setValue(draft);
        body.setFocused(composing && field == 2);
    }

    private int previewRows() {
        return (windowHeight - 26 - PREVIEW_Y) / 11;
    }

    private boolean starting() { return startupTicks < STARTUP_TICKS; }

    private void paintStartup(GuiGraphics g) {
        TrsSkin.rect(g, SPLASH_X, SPLASH_Y, SPLASH_W, SPLASH_H, TrsSkin.BLACK);
        int x = SPLASH_X + 1, y = SPLASH_Y + 1;
        int bandY = SPLASH_Y + SPLASH_H - SPLASH_BAND - 1;
        TrsSkin.rect(g, x, y, SPLASH_W - 2, bandY - y, 0xffedf4f5);
        TrsSkin.titleBar(g, x, y, SPLASH_W - 2, 26, true);
        TrsSkin.text(g, font, "KuaYue    /    KYN", x + 13, y + 9, TrsSkin.WHITE);
        // Postmark and cancellation bars. Use the same sprite as the desktop shortcut.
        for (int i = 0; i < 4; i++)
            TrsSkin.rect(g, x + 4 + i * 6, y + 81 + i * 7, 39 - i * 5, 2, 0xff8fa9bf);
        KuaYueDesktop.programIcon(g, x + 32, y + 56, program.icon(), 70);
        g.pose().pushPose();
        g.pose().translate(x + 113, y + 78, 0);
        g.pose().scale(2, 2, 1);
        TrsSkin.text(g, font, "Outlink Express 5", 0, 0, 0xff263c76);
        g.pose().popPose();
        TrsSkin.text(g, font, "跨越铁路电子邮件", x + 114, y + 108, TrsSkin.TEAL);
        TrsSkin.hline(g, x + 12, y + 155, SPLASH_W - 26, 0xff9eb3c4);
        TrsSkin.text(g, font, "KuaYue Team", x + 13, y + 170, 0xff485979);
        TrsSkin.textRight(g, font, "正在启动…", x + SPLASH_W - 16, y + 170, 0xff485979);
        KuaYueOsScreen.paintStatusBand(g, SPLASH_X + 1, bandY, SPLASH_W - 2, SPLASH_BAND,
                (startupTicks + partialTick) / 18f);
    }

    private void paintHome(GuiGraphics g) {
        TrsSkin.rect(g, LIST_X, 64, windowWidth - LIST_X - 7, windowHeight - 89, TrsSkin.WHITE);
        TrsSkin.sunken(g, LIST_X, 64, windowWidth - LIST_X - 7, windowHeight - 89);
        KuaYueDesktop.programIcon(g, 136, 77, program.icon(), 24);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(170, 78, 0);
        float titleScale = Math.min(1.5f, (windowWidth - 186f) / font.width(TITLE));
        pose.scale(titleScale, titleScale, 1);
        TrsSkin.text(g, font, TITLE, 0, 0, TrsSkin.NAVY);
        pose.popPose();
        TrsSkin.rect(g, 135, 106, windowWidth - 151, 1, 0xFF739ABA);
        TrsSkin.text(g, font, "电子邮件", 136, 119, TrsSkin.BLACK);
        long count = unreadCount();
        TrsSkin.textIn(g, font, count == 0 ? "› 打开收件箱" : "› 收件箱有 " + count + " 封未读邮件",
                144, 134, 18, TrsSkin.NAVY);
        TrsSkin.textIn(g, font, "› 创建新邮件", 144, 155, 18, TrsSkin.NAVY);
        TrsSkin.textIn(g, font, "› 查看已发送邮件", 144, 176, 18, TrsSkin.NAVY);
    }

    private long unreadCount() {
        return inbox.stream().map(tag -> (CompoundTag) tag).filter(item -> !item.getBoolean("read")).count();
    }

    private void paintMailbox(GuiGraphics g) {
        toolbarButton(g, 8, 70, "新建邮件", "mail", true);
        toolbarButton(g, 83, 53, "回复", "reply", selected() != null);
        toolbarButton(g, 141, 70, "收发邮件", "web", true);
        TrsSkin.rect(g, 7, 48, windowWidth - 14, 13, 0xFF627C91);
        TrsSkin.textIn(g, font, "文件夹", 10, 48, 13, TrsSkin.WHITE);
        TrsSkin.textIn(g, font, home ? "邮件主页" : sentFolder ? "已发送邮件" : "收件箱", 126, 48, 13, TrsSkin.WHITE);
        TrsSkin.rect(g, 7, 64, 107, 139, TrsSkin.WHITE);
        TrsSkin.sunken(g, 7, 64, 107, 139);
        folderLabel(g, 68, "邮件主页", home, true);
        TrsSkin.textIn(g, font, "本地文件夹", 27, 85, 17, TrsSkin.BLACK);
        long unread = unreadCount();
        folderLabel(g, 102, "收件箱" + (unread == 0 ? "" : " (" + unread + ")"), !home && !sentFolder, false);
        folderLabel(g, 119, "已发送邮件", !home && sentFolder, false);
        TrsSkin.rect(g, 7, 208, 107, 15, 0xFFD9E6F0);
        TrsSkin.textIn(g, font, "当前身份", 12, 208, 15, TrsSkin.BLACK);
        TrsSkin.rect(g, 7, 224, 107, 53, TrsSkin.WHITE);
        TrsSkin.sunken(g, 7, 224, 107, 53);
        var player = minecraft.player;
        String identity = player == null ? os.user : player.getGameProfile().getName();
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(identity, 95), 13, 228, 16, TrsSkin.BLACK);
        if (player != null) TrsSkin.textIn(g, font, OutlinkAddress.format(""), 13, 244, 16, TrsSkin.SILVER_DARK);
        if (home) {
            paintHome(g);
            return;
        }

        TrsSkin.rect(g, LIST_X, 64, windowWidth - LIST_X - 7, 105, TrsSkin.WHITE);
        TrsSkin.sunken(g, LIST_X, 64, windowWidth - LIST_X - 7, 105);
        TrsSkin.rect(g, LIST_X + 1, 65, windowWidth - LIST_X - 9, 17, 0xFFD9E6F0);
        TrsSkin.textIn(g, font, sentFolder ? "收件人" : "发件人", 134, 65, 17, TrsSkin.BLACK);
        TrsSkin.textIn(g, font, "主题", 220, 65, 17, TrsSkin.BLACK);
        TrsSkin.textIn(g, font, "时间", windowWidth - 76, 65, 17, TrsSkin.BLACK);
        ListTag folder = folder();
        int offset = Math.min(rowOffset, Math.max(0, folder.size() - LIST_ROWS));
        for (int i = 0; i < LIST_ROWS && i + offset < folder.size(); i++) {
            var item = folder.getCompound(folder.size() - 1 - i - offset);
            int y = LIST_Y + i * ROW;
            boolean selected = item.getString("id").equals(selection);
            if (selected) TrsSkin.rect(g, LIST_X + 1, y, windowWidth - LIST_X - 9, ROW, TrsSkin.NAVY);
            int ink = selected ? TrsSkin.WHITE : TrsSkin.BLACK;
            if (!item.getBoolean("read")) TrsSkin.rect(g, 126, y + 5, 4, 4, selected ? TrsSkin.WHITE : 0xFF3159A2);
            TrsSkin.textIn(g, font, font.plainSubstrByWidth(peer(item), 80), 134, y, ROW, ink);
            TrsSkin.textIn(g, font, font.plainSubstrByWidth(item.getString("subject"), windowWidth - 305), 220, y, ROW, ink);
            String time = DATE.format(Instant.ofEpochMilli(item.getLong("time")).atZone(RailwayClock.ZONE));
            TrsSkin.textIn(g, font, time, windowWidth - 76, y, ROW, ink);
        }

        TrsSkin.rect(g, LIST_X, 175, windowWidth - LIST_X - 7, windowHeight - 200, TrsSkin.WHITE);
        TrsSkin.sunken(g, LIST_X, 175, windowWidth - LIST_X - 7, windowHeight - 200);
        var item = selected();
        if (item == null) {
            TrsSkin.textIn(g, font, folder.isEmpty() ? "此文件夹没有邮件。" : "选择邮件以预览。", 128, 179, 18, TrsSkin.BLACK);
        } else {
            TrsSkin.rect(g, LIST_X + 1, 176, windowWidth - LIST_X - 9, 29, 0xFFE4EDF5);
            TrsSkin.textIn(g, font, (sentFolder ? "收件人  " : "发件人  ") + OutlinkAddress.format(peer(item)), 128, 176, 14, TrsSkin.BLACK);
            TrsSkin.textIn(g, font, font.plainSubstrByWidth("主题  " + item.getString("subject"), windowWidth - 142), 128, 190, 14, TrsSkin.BLACK);
            var lines = preview(item);
            int start = Math.min(previewOffset, Math.max(0, lines.size() - previewRows()));
            for (int i = 0; i < previewRows() && i + start < lines.size(); i++) {
                g.drawString(font, lines.get(i + start), 128, PREVIEW_Y + i * 11, TrsSkin.BLACK, false);
            }
        }
    }

    private void toolbarButton(GuiGraphics g, int x, int width, String label, String icon, boolean enabled) {
        TrsSkin.button(g, font, "", x, 23, width, 20, enabled, false);
        if ("mail".equals(icon)) KuaYueDesktop.programIcon(g, x + 5, 27, program.icon(), 12);
        else if ("web".equals(icon)) KuaYueDesktop.paintIcon(g, x + 5, 27, 12, "web");
        else TrsSkin.textIn(g, font, "↶", x + 7, 23, 20, enabled ? TrsSkin.NAVY : TrsSkin.SILVER_DARK);
        TrsSkin.textIn(g, font, label, x + 21, 23, 20, enabled ? TrsSkin.BLACK : TrsSkin.SILVER_DARK);
    }

    private void folderLabel(GuiGraphics g, int y, String label, boolean selected, boolean root) {
        int left = root ? 11 : 24;
        if (selected) TrsSkin.rect(g, left, y, 112 - left, 17, TrsSkin.NAVY);
        if (root) KuaYueDesktop.programIcon(g, left + 2, y + 2, program.icon(), 12);
        else KuaYueDesktop.paintIcon(g, left + 2, y + 2, 12, "folder");
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(label, 95 - left), left + 16, y, 17,
                selected ? TrsSkin.WHITE : TrsSkin.BLACK);
    }

    private void openFolder(boolean sent) {
        home = false;
        sentFolder = sent;
        selection = "";
        rowOffset = previewOffset = 0;
    }

    private void paintCompose(GuiGraphics g, boolean active) {
        TrsSkin.button(g, font, "发送", 8, 23, 64, 20, !sending, false);
        TrsSkin.button(g, font, "取消", 77, 23, 64, 20, !sending, false);
        TrsSkin.textIn(g, font, "收件人", 13, 49, 19, TrsSkin.BLACK);
        TrsSkin.textIn(g, font, "主题", 13, 76, 19, TrsSkin.BLACK);
        recipient.paint(g, font, 64, 49, windowWidth - 77, 19, active && field == 0);
        subject.paint(g, font, 64, 76, windowWidth - 77, 19, active && field == 1);
        if (recipient.value().isEmpty()) {
            TrsSkin.textIn(g, font, "玩家名@outlink.ky", 72, 49, 19, TrsSkin.SILVER_DARK);
        }
        body.render(g, -1, -1, 0);
    }

    private List<FormattedCharSequence> preview(CompoundTag item) {
        var result = new ArrayList<FormattedCharSequence>();
        for (String line : item.getString("body").split("\n", -1)) {
            if (line.isEmpty()) result.add(FormattedCharSequence.EMPTY);
            else result.addAll(font.split(Component.literal(line).withStyle(Style.EMPTY), windowWidth - 142));
        }
        return result;
    }

    private String peer(CompoundTag item) { return item.getString(sentFolder ? "to" : "from"); }
    private ListTag folder() { return sentFolder ? sent : inbox; }

    private CompoundTag selected() {
        if (home) return null;
        for (Tag tag : folder()) {
            var item = (CompoundTag) tag;
            if (item.getString("id").equals(selection)) return item;
        }
        return null;
    }

    private void focus(int next) {
        field = next;
        body.setFocused(next == 2);
    }

    private void compose(CompoundTag reply) {
        recipient.set(reply == null ? "" : OutlinkAddress.format(peer(reply)));
        subject.set(reply == null ? "" : "Re: " + reply.getString("subject"));
        body.setValue("");
        composing = true;
        status = "";
        focus(reply == null ? 0 : 2);
    }

    private void send() {
        if (sending) return;
        if (recipient.value().isBlank() || subject.value().isBlank() || body.getValue().isBlank()) {
            KuaYueOsSound.DING.play();
            status = "请填写收件人、主题和正文。";
            return;
        }
        if (OutlinkAddress.playerName(recipient.value()) == null) {
            KuaYueOsSound.DING.play();
            status = "收件人格式应为 玩家名@outlink.ky。";
            return;
        }
        if (request("send", recipient.value().strip(), subject.value(), body.getValue())) {
            sending = true;
            status = "正在投递…";
        } else KuaYueOsSound.CHORD.play();
    }

    private boolean request(String action, String target, String title, String text) {
        var connection = minecraft.getConnection();
        if (connection == null || !NetworkRegistry.hasChannel(connection, KynNetwork.MailRequest.TYPE.id())) {
            status = "当前服务器未启用 " + TITLE + "。";
            sending = false;
            return false;
        }
        PacketDistributor.sendToServer(new KynNetwork.MailRequest(action, target, title, text));
        return true;
    }

    @Override public void tick() {
        if (starting()) startupTicks++;
        var connection = minecraft.getConnection();
        if (connection != null) {
            var data = KynNetwork.takeMail(connection.getConnection());
            if (data != null) {
                var knownIds = new java.util.HashSet<String>();
                for (int i = 0; i < inbox.size(); i++) knownIds.add(inbox.getCompound(i).getString("id"));
                inbox = data.getList("inbox", Tag.TAG_COMPOUND);
                if (inbox.stream().map(tag -> (CompoundTag) tag)
                        .anyMatch(mail -> !mail.getBoolean("read") && !knownIds.contains(mail.getString("id")))) {
                    KuaYueOsSound.CHIMES.play();
                }
                sent = data.getList("sent", Tag.TAG_COMPOUND);
                if (data.contains("send")) {
                    sending = false;
                    String result = data.getString("send");
                    if (result.isEmpty()) {
                        composing = false;
                        KuaYueOsSound.NOTIFY.play();
                    } else KuaYueOsSound.CHORD.play();
                    status = result.isEmpty() ? "邮件已投递。" : result;
                }
            }
        }
        if (++refreshTicks % 160 == 0) request("list", "", "", "");
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (starting()) return true;
        if (button != 0) return false;
        double x = x(mx), y = y(my);
        if (within(x, y, windowWidth - 17, 6, 12, 11)) onClose();
        else if (within(x, y, windowWidth - 41, 6, 11, 11)) os.minimize(program);
        else if (within(x, y, windowWidth - 29, 6, 11, 11)) toggleMaximized();
        else if (within(x, y, 0, 0, windowWidth, 20)) {
            if (bounds.maximized()) return true;
            dragging = true;
            grabX = mx - bounds.x();
            grabY = my - bounds.y();
        } else if (!containsWindowPoint(mx, my)) {
            if (!viewport.handleTaskbar(os, mx, my)) os.clickDesktop(viewport, mx, my);
        } else if (composing) {
            if (within(x, y, 8, 23, 64, 20)) send();
            else if (within(x, y, 77, 23, 64, 20) && !sending) composing = false;
            else if (within(x, y, 64, 49, windowWidth - 77, 19)) {
                focus(0);
                recipient.click(font, (float) x - 68, windowWidth - 85);
            } else if (within(x, y, 64, 76, windowWidth - 77, 19)) {
                focus(1);
                subject.click(font, (float) x - 68, windowWidth - 85);
            } else if (body.mouseClicked(x, y, button)) {
                focus(2);
            }
        } else if (within(x, y, 8, 23, 70, 20)) compose(null);
        else if (within(x, y, 83, 23, 53, 20) && selected() != null) compose(selected());
        else if (within(x, y, 141, 23, 70, 20)) request("list", "", "", "");
        else if (within(x, y, 9, 68, 103, 17)) home = true;
        else if (within(x, y, 23, 102, 89, 34)) openFolder(y >= 119);
        else if (home) {
            if (within(x, y, 140, 134, 180, 18)) openFolder(false);
            else if (within(x, y, 140, 155, 180, 18)) compose(null);
            else if (within(x, y, 140, 176, 180, 18)) openFolder(true);
        } else if (within(x, y, LIST_X + 1, LIST_Y, windowWidth - LIST_X - 9, LIST_ROWS * ROW)) {
            ListTag folder = folder();
            int offset = Math.min(rowOffset, Math.max(0, folder.size() - LIST_ROWS));
            int index = folder.size() - 1 - offset - (int) ((y - LIST_Y) / ROW);
            if (index >= 0) {
                var mail = folder.getCompound(index);
                selection = mail.getString("id");
                previewOffset = 0;
                if (!sentFolder && !mail.getBoolean("read")) request("read", selection, "", "");
            }
        }
        return true;
    }

    @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragging && button == 0) {
            bounds.move(mx - grabX, my - grabY);
            return true;
        }
        if (composing && field == 2 && body.mouseDragged(x(mx), y(my), button, dx / bounds.scaleX(), dy / bounds.scaleY())) return true;
        return os.dragShortcut(viewport, mx, my, button);
    }

    @Override public boolean mouseReleased(double mx, double my, int button) {
        if (dragging) {
            dragging = false;
            return true;
        }
        if (composing) body.mouseReleased(x(mx), y(my), button);
        return os.releaseShortcut(viewport, mx, my, button);
    }

    @Override public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (starting() || !containsWindowPoint(mx, my) || vertical == 0) return false;
        if (composing) return body.mouseScrolled(x(mx), y(my), horizontal, vertical);
        int step = vertical > 0 ? -1 : 1;
        if (y(my) < 175) rowOffset = Math.clamp(rowOffset + step, 0, Math.max(0, folder().size() - LIST_ROWS));
        else if (selected() != null) previewOffset = Math.clamp(previewOffset + step, 0, Math.max(0, preview(selected()).size() - previewRows()));
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (os.runShortcut(key, modifiers)) return true;
        if (!composing) return super.keyPressed(key, scan, modifiers);
        if (key == GLFW.GLFW_KEY_ESCAPE && !sending) composing = false;
        else if (key == GLFW.GLFW_KEY_TAB) focus(Math.floorMod(field + (hasShiftDown() ? -1 : 1), 3));
        else if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && hasControlDown()) send();
        else if (field == 2) return body.keyPressed(key, scan, modifiers);
        else return (field == 0 ? recipient : subject).keyPressed(minecraft, key, modifiers);
        return true;
    }

    @Override public boolean charTyped(char c, int modifiers) {
        if (!composing || Character.isISOControl(c)) return false;
        if (field == 2) return body.charTyped(c, modifiers);
        (field == 0 ? recipient : subject).insert(String.valueOf(c));
        return true;
    }
}
